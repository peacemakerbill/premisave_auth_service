package com.premisave.auth.idverify;

import com.premisave.auth.entity.IdVerificationAttempt;
import com.premisave.auth.entity.User;
import com.premisave.auth.enums.IdType;
import com.premisave.auth.enums.SecurityEventType;
import com.premisave.auth.exception.ApiException;
import com.premisave.auth.idverify.IdVerificationResult.Check;
import com.premisave.auth.repository.IdVerificationAttemptRepository;
import com.premisave.auth.repository.UserRepository;
import com.premisave.auth.service.security.RequestAttributes;
import com.premisave.auth.service.security.SecurityAuditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Checks a photo of an identity document on the spot and, when it passes, saves the document number on the profile.
 *
 * What is checked, in this order, and why:
 *  1. The picture is a real, readable picture of a usable size, sharp, and neither too dark nor washed out. A
 *     document you cannot read is not a document you can verify.
 *  2. It carries no trace of an editing program in its metadata.
 *  3. The text is read. The kind of document must fit the one chosen, the person's first and last name from the profile
 *     must be on it, and a document number must be found: from the machine readable lines when there are any (their
 *     check digits must add up), otherwise next to a number label, otherwise typed by the person and found on the page.
 *  4. The expiry date, when there is one, is in the future.
 *  5. The number is not already linked to the most accounts one document may verify (3 unless an administrator changed it).
 *
 * The picture is analysed in memory and thrown away. Only the outcome of each try is kept, never the picture and never
 * the number, so the attempt log carries no personal data.
 *
 * Honest limits: this proves the picture is clear, unaltered as far as these checks can see, and consistent with the
 * profile. It cannot prove the document is genuine against a national register, and a skilled forger can defeat any
 * single heuristic. Where a register lookup is available it can be added as one more check.
 */
@Slf4j
@Service
public class IdVerificationService {

    private final IdVerificationProperties props;
    private final OcrEngine ocr;
    private final UserRepository users;
    private final IdVerificationAttemptRepository attempts;
    private final SecurityAuditService audit;
    private final Clock clock;
    private final Semaphore slots;

    public IdVerificationService(IdVerificationProperties props, OcrEngine ocr, UserRepository users,
                                 IdVerificationAttemptRepository attempts, SecurityAuditService audit, Clock clock) {
        this.props = props;
        this.ocr = ocr;
        this.users = users;
        this.attempts = attempts;
        this.audit = audit;
        this.clock = clock;
        this.slots = new Semaphore(Math.max(1, props.getMaxParallelChecks()), true);
    }

    public IdVerificationResult verify(String email, IdType type, MultipartFile front, MultipartFile back, String typedNumber) {
        if (!props.isEnabled()) {
            throw ApiException.unavailable("Identity checks are switched off on this server.");
        }
        User user = users.findByEmail(email).orElseThrow(() -> ApiException.notFound("User not found"));
        if (blank(user.getFirstName()) || blank(user.getLastName())) {
            throw ApiException.badRequest("Add your first and last name to your profile first. They are matched against the document.");
        }
        if (front == null || front.isEmpty()) {
            throw ApiException.badRequest("Add a photo of the front of the document.");
        }
        int used = (int) attempts.countByUserIdAndAtAfter(user.getId(), LocalDateTime.now(clock).minusHours(24));
        if (used >= props.getMaxAttemptsPerDay()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "You have tried too many times today. Please try again tomorrow, or contact support.");
        }
        if (!ocr.available()) {
            throw ApiException.unavailable("Document checks are temporarily unavailable. Please try again later.");
        }

        List<Check> checks = new ArrayList<>();
        List<BufferedImage> images = new ArrayList<>();
        List<byte[]> raw = new ArrayList<>();
        List<Boolean> cut = new ArrayList<>();
        load(front, "front", checks, images, raw, cut);
        if (back != null && !back.isEmpty()) {
            load(back, "back", checks, images, raw, cut);
        }

        // 1 and 2: the pictures themselves. Stop here when they are not good enough: reading them would waste time.
        if (checks.stream().allMatch(Check::passed)) {
            for (int i = 0; i < images.size(); i++) {
                pictureChecks(images.get(i), raw.get(i), cut.get(i), images.size() > 1 ? (i == 0 ? "front" : "back") : null, checks);
            }
        }
        if (checks.stream().anyMatch(c -> !c.passed())) {
            return finish(user, type, checks, null, null, "REJECTED", used);
        }

        // 3 to 5: read the text.
        List<String> lines = readAll(images);
        LocalDate today = LocalDate.now(clock);
        IdTextParser.Parsed parsed = IdTextParser.parse(lines, today);

        checks.add(parsed.readableWords() >= props.getMinReadableWords()
                ? pass("READABLE", "Text can be read")
                : fail("UNREADABLE", "Text can be read", "We could not read enough printed text. Lay the document flat, fill the frame, avoid reflections and try again."));

        boolean wrongKind = IdTextParser.contradicts(parsed.hintedTypes(), type);
        checks.add(wrongKind
                ? fail("WRONG_DOCUMENT_TYPE", "Document type", "The words on this picture do not look like a " + type.getLabel().toLowerCase()
                        + ". Choose the right type, or add the right document.")
                : pass("DOCUMENT_TYPE", "Document type"));

        Optional<Mrz.Data> zone = parsed.mrz().data();
        if (parsed.mrz().found() && zone.isEmpty()) {
            checks.add(fail("MRZ_INVALID", "Machine readable lines",
                    "The two or three lines of letters and < signs at the bottom did not pass their check digits. Take the picture again, closer and sharper, so they can be read exactly."));
        } else if (zone.isPresent()) {
            checks.add(pass("MRZ_VALID", "Machine readable lines"));
        }

        boolean nameOk = IdTextParser.containsName(lines, user.getFirstName(), user.getLastName())
                || zone.map(z -> IdTextParser.sameName(z.surname(), z.givenNames(), user.getFirstName(), user.getLastName())).orElse(false);
        checks.add(nameOk
                ? pass("NAME_MATCH", "Name matches your profile")
                : fail("NAME_MISMATCH", "Name matches your profile",
                        "We could not find \"" + user.getFirstName().trim() + " " + user.getLastName().trim()
                                + "\" on the document. Your first and last name on your profile must be the same as on the document. Correct the profile, or check the picture is clear."));

        String number = null;
        boolean needsNumber = false;
        String typed = typedNumber == null ? "" : typedNumber.trim();
        List<String> candidates = new ArrayList<>(parsed.labelledNumbers());
        zone.ifPresent(z -> candidates.add(0, z.documentNumber()));
        if (!typed.isEmpty()) {
            Set<String> pool = new LinkedHashSet<>(candidates);
            pool.addAll(parsed.otherNumbers());
            boolean found = pool.stream().anyMatch(c -> IdTextParser.sameNumber(c, typed));
            if (found) {
                number = IdTextParser.normalize(typed);
                checks.add(pass("NUMBER", "Document number"));
            } else {
                checks.add(fail("NUMBER_NOT_ON_DOCUMENT", "Document number",
                        "The number you typed does not appear on the document. Check it, or take a clearer picture of the part that shows it."));
            }
        } else if (zone.isPresent()) {
            number = IdTextParser.normalize(zone.get().documentNumber());
            checks.add(pass("NUMBER", "Document number"));
        } else {
            Set<String> distinct = new LinkedHashSet<>();
            for (String c : parsed.labelledNumbers()) {
                String n = IdTextParser.normalize(c);
                if (distinct.stream().noneMatch(d -> IdTextParser.sameNumber(d, n))) {
                    distinct.add(n);
                }
            }
            if (distinct.size() == 1) {
                number = distinct.iterator().next();
                checks.add(pass("NUMBER", "Document number"));
            } else {
                needsNumber = true;
                checks.add(fail("NUMBER_UNCERTAIN", "Document number",
                        distinct.isEmpty()
                                ? "We could not pick out the document number with certainty. Type it in the box and send again. It must appear on the document."
                                : "We found more than one possible number. Type the right one in the box and send again."));
            }
        }

        LocalDate expiry = zone.map(Mrz.Data::expiry).orElse(null);
        List<LocalDate> expiryDates = expiry != null ? List.of(expiry) : parsed.expiryDates();
        if (IdTextParser.expired(expiryDates, today)) {
            checks.add(fail("EXPIRED", "Not expired", "This document has expired. Use a valid one."));
        } else {
            checks.add(pass("NOT_EXPIRED", "Not expired"));
            if (expiry == null && !expiryDates.isEmpty()) {
                expiry = expiryDates.stream().max(LocalDate::compareTo).orElse(null);
            }
        }

        boolean othersFailed = checks.stream().anyMatch(c -> !c.passed() && !c.code().equals("NUMBER_UNCERTAIN"));
        if (number != null && !othersFailed) {
            String key = type.name() + ":" + number;
            int limit = Math.max(1, props.getMaxAccountsPerDocument());
            if (users.countByIdNumberKeyAndIdNot(key, user.getId()) >= limit) {
                checks.add(fail("NUMBER_IN_USE", "Document not over its account limit", inUseMessage(limit)));
                return finish(user, type, checks, null, null, "REJECTED", used);
            }
            checks.add(pass("NUMBER_UNIQUE", "Document not over its account limit"));
            return save(user, type, number, key, expiry, checks, used);
        }
        if (needsNumber && !othersFailed) {
            return finish(user, type, checks, null, null, "NEEDS_NUMBER", used);
        }
        return finish(user, type, checks, null, null, "REJECTED", used);
    }

    /** What the profile screen needs: whether a document is verified, which one, with the number masked. */
    public IdVerificationResult status(String email) {
        User user = users.findByEmail(email).orElseThrow(() -> ApiException.notFound("User not found"));
        int used = (int) attempts.countByUserIdAndAtAfter(user.getId(), LocalDateTime.now(clock).minusHours(24));
        int left = Math.max(0, props.getMaxAttemptsPerDay() - used);
        if (user.isIdVerified()) {
            return new IdVerificationResult(true, "VERIFIED", "Your " + label(user.getIdType()) + " is verified.", List.of(),
                    user.getIdType(), IdTextParser.mask(user.getIdNumber()), user.getIdExpiresAt(), left);
        }
        return new IdVerificationResult(false, "NOT_VERIFIED", "Add a photo of your national ID or driving licence to finish your profile.",
                List.of(), null, null, null, left);
    }

    // ---------------------------------------------------------------- internals

    private static String inUseMessage(int limit) {
        return "This document is already linked to the most Premisave accounts it can verify (" + limit
                + "). If one of them is yours, sign in to it. Otherwise contact support.";
    }

    private IdVerificationResult save(User user, IdType type, String number, String key, LocalDate expiry, List<Check> checks, int used) {
        user.setIdType(type);
        user.setIdNumber(number);
        user.setIdNumberKey(key);
        user.setIdVerified(true);
        user.setIdVerifiedAt(LocalDateTime.now(clock));
        user.setIdExpiresAt(expiry);
        try {
            users.save(user);
        } catch (DuplicateKeyException e) {
            // An older database may still hold the unique index on the document number. It is dropped at start up.
            checks.add(fail("NUMBER_IN_USE", "Document not over its account limit", inUseMessage(Math.max(1, props.getMaxAccountsPerDocument()))));
            return finish(user, type, checks, null, null, "REJECTED", used);
        }
        audit.event(SecurityEventType.ID_VERIFIED).user(user.getId()).actor(user.getId())
                .client(RequestAttributes.currentClient())
                .reason("Identity document verified")
                .detail("documentType", type.name())
                .write();
        return finish(user, type, checks, number, expiry, "VERIFIED", used);
    }

    private IdVerificationResult finish(User user, IdType type, List<Check> checks, String number, LocalDate expiry, String status, int used) {
        List<String> failed = checks.stream().filter(c -> !c.passed()).map(Check::code).toList();
        IdVerificationAttempt attempt = new IdVerificationAttempt();
        attempt.setUserId(user.getId());
        attempt.setIdType(type);
        attempt.setOutcome(status);
        attempt.setFailedChecks(failed);
        attempt.setAt(LocalDateTime.now(clock));
        try {
            attempts.save(attempt);
        } catch (RuntimeException e) {
            log.warn("Could not record an identity check attempt: {}", e.getMessage());
        }
        if (!"VERIFIED".equals(status)) {
            audit.event(SecurityEventType.ID_VERIFICATION_FAILED).user(user.getId()).actor(user.getId())
                    .client(RequestAttributes.currentClient())
                    .reason("Identity document was not accepted")
                    .detail("outcome", status)
                    .detail("failed", String.join(",", failed))
                    .write();
        }
        int left = Math.max(0, props.getMaxAttemptsPerDay() - used - 1);
        String message = switch (status) {
            case "VERIFIED" -> "Your " + label(type) + " is verified and saved on your profile.";
            case "NEEDS_NUMBER" -> checks.stream().filter(c -> !c.passed()).map(Check::detail).findFirst()
                    .orElse("Type the document number and send again.");
            default -> checks.stream().filter(c -> !c.passed()).map(Check::detail).findFirst()
                    .orElse("The document could not be verified.");
        };
        return new IdVerificationResult("VERIFIED".equals(status), status, message, checks, type,
                number == null ? null : IdTextParser.mask(number), expiry, left);
    }

    /**
     * Decodes one picture. The document is then cut out of it, stood upright and straightened (when it can be found), so
     * the checks and the reader see the document and not the table around it. {@code cut} records whether that worked.
     */
    private void load(MultipartFile file, String side, List<Check> checks, List<BufferedImage> images, List<byte[]> raw, List<Boolean> cut) {
        String title = "Picture of the " + side;
        long max = props.getMaxFileSizeMb() * 1024L * 1024L;
        if (file.getSize() > max) {
            checks.add(fail("TOO_LARGE", title, "Each picture must be " + props.getMaxFileSizeMb() + " MB or smaller."));
            return;
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            checks.add(fail("UNREADABLE_FILE", title, "The picture could not be read. Try another one."));
            return;
        }
        try {
            BufferedImage decoded = ImageAnalysis.decode(data, props.getMaxPixels());
            DocumentNormalizer.Result found = props.isAutoCrop() ? DocumentNormalizer.normalize(decoded) : new DocumentNormalizer.Result(decoded, false);
            images.add(found.image());
            cut.add(found.cardFound());
            raw.add(data);
            checks.add(pass("FILE_" + side.toUpperCase(), title));
        } catch (IllegalArgumentException e) {
            checks.add(fail("UNREADABLE_FILE", title, e.getMessage() + " Use a JPEG or PNG picture."));
        }
    }

    private void pictureChecks(BufferedImage image, byte[] data, boolean cut, String side, List<Check> checks) {
        String where = side == null ? "" : " (" + side + ")";
        ImageAnalysis.Metrics m = ImageAnalysis.measure(image);

        // With the document cut out, what matters is how many pixels the document itself has, however small it sits in the photo.
        boolean bigEnough = cut ? Math.max(m.width(), m.height()) >= props.getMinCardLongSide() : m.shortSide() >= props.getMinShortSide();
        checks.add(bigEnough
                ? pass("RESOLUTION", "Picture size" + where)
                : fail("TOO_SMALL", "Picture size" + where, cut
                        ? "The document is too small in the picture (only " + Math.max(m.width(), m.height()) + " pixels across). Move closer so it fills most of the frame, or use the camera at full quality."
                        : "The picture is too small to read (" + m.width() + " by " + m.height() + "). Move closer, or use the camera at full quality."));

        checks.add(m.sharpness() >= props.getMinSharpness()
                ? pass("SHARP", "Sharpness" + where)
                : fail("BLURRY", "Sharpness" + where, "The picture is blurred. Hold the phone steady, let it focus, and take it again."));

        boolean exposureOk = m.brightness() >= props.getMinBrightness() && m.brightness() <= props.getMaxBrightness() && m.contrast() >= props.getMinContrast();
        String exposureHint = m.brightness() < props.getMinBrightness() ? "It is too dark. Take it in good light."
                : m.brightness() > props.getMaxBrightness() ? "It is too bright or washed out. Avoid direct light and reflections."
                : "It looks flat and washed out. Take it in even daylight, on a plain dark surface.";
        checks.add(exposureOk ? pass("LIGHT", "Lighting" + where) : fail("BAD_LIGHT", "Lighting" + where, exposureHint));

        List<String> traces = TamperAnalysis.editorTraces(data);
        checks.add(traces.isEmpty()
                ? pass("NOT_EDITED", "Not edited" + where)
                : fail("EDITED", "Not edited" + where,
                        "This picture has been saved by an editing program (" + traces.get(0) + "). Take a new photo of the document with your camera and send that."));
    }

    /** Reads every picture. A slot limits how many readings run at once, because reading is heavy. */
    private List<String> readAll(List<BufferedImage> images) {
        boolean got;
        try {
            got = slots.tryAcquire(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.unavailable("Document checks are busy. Please try again in a moment.");
        }
        if (!got) {
            throw ApiException.unavailable("Document checks are busy. Please try again in a moment.");
        }
        try {
            List<String> lines = new ArrayList<>();
            for (BufferedImage image : images) {
                lines.addAll(ocr.read(DocumentNormalizer.enhance(image)));
            }
            return lines;
        } catch (IOException e) {
            log.warn("Reading an identity document failed: {}", e.getMessage());
            throw ApiException.unavailable("Document checks are temporarily unavailable. Please try again later.");
        } finally {
            slots.release();
        }
    }

    private static Check pass(String code, String title) {
        return new Check(code, title, true, null);
    }

    private static Check fail(String code, String title, String detail) {
        return new Check(code, title, false, detail);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String label(IdType type) {
        return type == null ? "document" : type.getLabel().toLowerCase();
    }
}
