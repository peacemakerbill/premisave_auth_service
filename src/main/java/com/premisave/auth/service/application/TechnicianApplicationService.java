package com.premisave.auth.service.application;

import com.premisave.auth.dto.TechnicianDtos.ApplicationForm;
import com.premisave.auth.dto.TechnicianDtos.ApplicationSummary;
import com.premisave.auth.dto.TechnicianDtos.ApplicationView;
import com.premisave.auth.dto.TechnicianDtos.Decision;
import com.premisave.auth.dto.TechnicianDtos.DocumentOption;
import com.premisave.auth.dto.TechnicianDtos.Limits;
import com.premisave.auth.dto.TechnicianDtos.Meta;
import com.premisave.auth.dto.TechnicianDtos.MineResponse;
import com.premisave.auth.dto.TechnicianDtos.Option;
import com.premisave.auth.dto.TechnicianDtos.SkillInput;
import com.premisave.auth.dto.TechnicianDtos.StaffApplicationView;
import com.premisave.auth.dto.TechnicianDtos.StatsView;
import com.premisave.auth.dto.application.ApplicationDtos.PageResponse;
import com.premisave.auth.entity.ReviewNote;
import com.premisave.auth.entity.TechnicianApplication;
import com.premisave.auth.entity.TechnicianApplicationEvent;
import com.premisave.auth.entity.TechnicianDocument;
import com.premisave.auth.entity.TechnicianProfile;
import com.premisave.auth.entity.TechnicianSkill;
import com.premisave.auth.entity.User;
import com.premisave.auth.enums.AvailabilityStatus;
import com.premisave.auth.enums.Role;
import com.premisave.auth.enums.SecurityEventType;
import com.premisave.auth.enums.SecuritySeverity;
import com.premisave.auth.enums.SkillLevel;
import com.premisave.auth.enums.TechnicianApplicationStatus;
import com.premisave.auth.enums.TechnicianCategory;
import com.premisave.auth.enums.TechnicianDocumentType;
import com.premisave.auth.exception.ApiException;
import com.premisave.auth.repository.TechnicianApplicationRepository;
import com.premisave.auth.repository.TechnicianProfileRepository;
import com.premisave.auth.repository.UserRepository;
import com.premisave.auth.service.ProfileService;
import com.premisave.auth.service.security.RequestAttributes;
import com.premisave.auth.service.security.SecurityAuditService;
import com.premisave.auth.service.storage.FileStorageService;
import com.premisave.auth.service.storage.FileStorageService.StoredFile;
import com.premisave.auth.service.storage.FileStorageService.StoredFolder;
import com.premisave.auth.technician.TechnicianMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Applying to become a technician, and the staff review of those applications.
 *
 * The applicant is a CLIENT whose profile is complete (so a verified identity document is already on file). They
 * describe their trades and skills, attach proof of their work and submit. Admin, operations and finance staff approve,
 * ask for changes or reject. Approval changes the account's role to TECHNICIAN and creates the technician profile that
 * customers search.
 */
@Slf4j
@Service
public class TechnicianApplicationService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final Set<Role> DECIDERS = Set.of(Role.ADMIN, Role.OPERATIONS, Role.FINANCE);
    private static final int MAX_SKILLS = 25;
    private static final int MIN_BIO = 30;

    /** Skills offered as quick picks in the app, so most people type nothing. */
    private static final List<String> SKILL_SUGGESTIONS = List.of(
            "Pipe fitting", "Leak repair", "Drain unblocking", "Water heater installation", "Tap and shower repair",
            "House wiring", "Fuse box and breakers", "Lighting installation", "Socket and switch repair", "Solar installation",
            "Door and window fitting", "Cabinet making", "Furniture repair", "Roof repair", "Gutter cleaning",
            "Wall painting", "Plastering", "Wallpaper", "Floor and wall tiling", "Brick and block laying",
            "Welding", "Gate and grille fabrication", "AC installation", "AC servicing", "Refrigerator repair",
            "Washing machine repair", "Lock change", "CCTV installation", "Glass cutting and fitting", "Deep cleaning",
            "Fumigation", "Lawn care", "Water tank installation", "Pump repair");

    private final TechnicianApplicationRepository repository;
    private final TechnicianProfileRepository profiles;
    private final UserRepository userRepository;
    private final ApplicationNumberGenerator numbers;
    private final FileStorageService storage;
    private final TechnicianApplicationEmails emails;
    private final CurrentUser currentUser;
    private final MongoTemplate mongo;
    private final SecurityAuditService audit;
    private final RedisTemplate<String, Object> redisTemplate;
    private final long maxFileBytes;
    private final String maxFileLabel;
    private final int maxDocuments;

    public TechnicianApplicationService(TechnicianApplicationRepository repository,
                                        TechnicianProfileRepository profiles,
                                        UserRepository userRepository,
                                        ApplicationNumberGenerator numbers,
                                        FileStorageService storage,
                                        TechnicianApplicationEmails emails,
                                        CurrentUser currentUser,
                                        MongoTemplate mongo,
                                        SecurityAuditService audit,
                                        RedisTemplate<String, Object> redisTemplate,
                                        @Value("${technician.max-file-size-mb:8}") int maxFileSizeMb,
                                        @Value("${technician.max-documents:20}") int maxDocuments) {
        this.repository = repository;
        this.profiles = profiles;
        this.userRepository = userRepository;
        this.numbers = numbers;
        this.storage = storage;
        this.emails = emails;
        this.currentUser = currentUser;
        this.mongo = mongo;
        this.audit = audit;
        this.redisTemplate = redisTemplate;
        this.maxFileBytes = maxFileSizeMb * 1024L * 1024L;
        this.maxFileLabel = maxFileSizeMb + "MB";
        this.maxDocuments = maxDocuments;
    }

    // ------------------------------------------------------------------
    // Applicant side
    // ------------------------------------------------------------------

    public Meta meta() {
        return new Meta(
                Arrays.stream(TechnicianCategory.values()).map(c -> new Option(c.name(), c.getLabel(), null)).toList(),
                Arrays.stream(SkillLevel.values()).map(l -> new Option(l.name(), l.getLabel(), l.getDescription())).toList(),
                Arrays.stream(TechnicianDocumentType.values())
                        .map(t -> new DocumentOption(t.name(), t.getLabel(), t.getDescription(), t.isAllowsMultiple(), t.maxFiles(), t.isProof()))
                        .toList(),
                new Limits(maxFileBytes, maxFileLabel, ApplicationFileValidator.ALLOWED_MIME_TYPES, maxDocuments),
                Arrays.stream(TechnicianApplicationStatus.values()).map(s -> new Option(s.name(), s.getLabel(), s.getDescription())).toList(),
                SKILL_SUGGESTIONS);
    }

    /** The caller's latest application, and whether they may start one. */
    public MineResponse mine() {
        User user = currentUser.require();
        TechnicianApplication latest = repository.findFirstByApplicantIdOrderByCreatedAtDesc(user.getId()).orElse(null);
        boolean open = latest != null && latest.getStatus().isOpen();
        String reason = ineligibleReason(user);
        boolean canApply = !open && reason == null;
        return new MineResponse(canApply, open ? null : reason, latest == null ? null : view(latest));
    }

    public ApplicationView save(ApplicationForm form) {
        User user = currentUser.require();
        TechnicianApplication app = openOrNew(user);
        requireEditable(app);
        apply(app, form == null ? null : form, user);
        if (app.getStatus() == TechnicianApplicationStatus.DRAFT && app.getEvents().isEmpty()) {
            event(app, TechnicianApplicationStatus.DRAFT, "Application started", user, true);
        }
        return view(repository.save(app));
    }

    public ApplicationView uploadDocument(TechnicianDocumentType type, MultipartFile file, String description) {
        User user = currentUser.require();
        TechnicianApplication app = openOrNew(user);
        requireEditable(app);

        if (type == null) {
            throw ApiException.badRequest("Choose which kind of document you are uploading.");
        }
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Please choose a file to upload.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("We could not read that file. Please try again.");
        }
        ApplicationFileValidator.Detected detected = ApplicationFileValidator.validate(bytes, maxFileBytes, maxFileLabel);
        String hash = sha256(bytes);

        List<TechnicianDocument> docs = app.getDocuments();
        if (docs.size() >= maxDocuments) {
            throw ApiException.conflict("You have reached the limit of " + maxDocuments + " files. Remove one before adding another.");
        }
        for (TechnicianDocument existing : docs) {
            if (hash.equals(existing.getSha256())) {
                throw ApiException.conflict("This exact file is already attached as \"" + existing.getType().getLabel() + "\".");
            }
        }
        List<TechnicianDocument> sameType = docs.stream().filter(d -> d.getType() == type).toList();
        List<TechnicianDocument> toReplace = new ArrayList<>();
        if (type.isAllowsMultiple()) {
            if (sameType.size() >= type.maxFiles()) {
                throw ApiException.conflict("You can attach up to " + type.maxFiles() + " files for \"" + type.getLabel() + "\". Remove one first.");
            }
        } else {
            toReplace.addAll(sameType);
        }

        ensureFolder(app);
        String storedName = type.name() + "_" + LocalDateTime.now().format(STAMP) + "." + detected.extension();
        StoredFile uploaded = storage.upload(app.getStorageFolder(), storedName, detected.mimeType(), bytes);

        TechnicianDocument doc = new TechnicianDocument();
        doc.setType(type);
        doc.setOriginalFileName(ApplicationFileValidator.cleanFileName(file.getOriginalFilename()));
        doc.setStoredFileName(uploaded.name());
        doc.setMimeType(detected.mimeType());
        doc.setSizeBytes(bytes.length);
        doc.setSha256(hash);
        doc.setStorageKey(uploaded.key());
        doc.setDescription(clean(description, 200));
        docs.removeAll(toReplace);
        docs.add(doc);

        TechnicianApplication saved;
        try {
            saved = repository.save(app);
        } catch (RuntimeException e) {
            storage.delete(uploaded.key());
            throw e;
        }
        toReplace.forEach(old -> storage.delete(old.getStorageKey()));
        return view(saved);
    }

    public ApplicationView deleteDocument(String documentId) {
        User user = currentUser.require();
        TechnicianApplication app = latestOwned(user);
        requireEditable(app);
        TechnicianDocument doc = findDocument(app, documentId);
        app.getDocuments().remove(doc);
        TechnicianApplication saved = repository.save(app);
        storage.delete(doc.getStorageKey());
        return view(saved);
    }

    public ApplicationView submit() {
        User user = currentUser.require();
        TechnicianApplication app = latestOwned(user);
        requireEditable(app);
        List<String> issues = issues(app);
        if (!issues.isEmpty()) {
            throw ApiException.unprocessable("Some details are still missing from your application.", issues);
        }
        String reason = ineligibleReasonForSubmit(user);
        if (reason != null) {
            throw ApiException.conflict(reason);
        }
        boolean again = app.getSubmissionCount() > 0;
        app.setStatus(TechnicianApplicationStatus.SUBMITTED);
        app.setSubmissionCount(app.getSubmissionCount() + 1);
        app.setSubmittedAt(LocalDateTime.now());
        app.setApplicantName(CurrentUser.fullName(user));
        app.setApplicantPhone(user.getPhoneNumber());
        event(app, TechnicianApplicationStatus.SUBMITTED, again ? "Updates submitted" : "Application submitted", user, true);
        TechnicianApplication saved = repository.save(app);
        emails.submitted(saved, again);
        return view(saved);
    }

    public ApplicationView withdraw() {
        User user = currentUser.require();
        TechnicianApplication app = latestOwned(user);
        if (app.getStatus().isFinalState()) {
            throw ApiException.conflict("This application is already closed.");
        }
        app.setStatus(TechnicianApplicationStatus.WITHDRAWN);
        app.setDecidedAt(LocalDateTime.now());
        event(app, TechnicianApplicationStatus.WITHDRAWN, "You withdrew this application", user, true);
        TechnicianApplication saved = repository.save(app);
        emails.decided(saved, null);
        return view(saved);
    }

    public DownloadedFile downloadMine(String documentId) {
        User user = currentUser.require();
        TechnicianApplication app = latestOwned(user);
        return download(app, documentId);
    }

    /** A file ready to stream to the caller. */
    public record DownloadedFile(String fileName, String mimeType, byte[] content) {
    }

    // ------------------------------------------------------------------
    // Staff side
    // ------------------------------------------------------------------

    public PageResponse<ApplicationSummary> search(String q, List<TechnicianApplicationStatus> statuses, String sort, int page, int size) {
        currentUser.requireStaff();
        List<Criteria> filters = new ArrayList<>();
        if (statuses == null || statuses.isEmpty()) {
            filters.add(Criteria.where("status").ne(TechnicianApplicationStatus.DRAFT));
        } else {
            filters.add(Criteria.where("status").in(statuses));
        }
        if (q != null && !q.isBlank()) {
            Pattern pattern = Pattern.compile(Pattern.quote(q.trim()), Pattern.CASE_INSENSITIVE);
            filters.add(new Criteria().orOperator(
                    Criteria.where("applicationNumber").regex(pattern),
                    Criteria.where("applicantName").regex(pattern),
                    Criteria.where("applicantEmail").regex(pattern),
                    Criteria.where("applicantPhone").regex(pattern),
                    Criteria.where("city").regex(pattern)));
        }
        Query query = new Query(new Criteria().andOperator(filters.toArray(new Criteria[0])));
        long total = mongo.count(query, TechnicianApplication.class);
        Sort order = switch (sort == null ? "" : sort) {
            case "newest" -> Sort.by(Sort.Direction.DESC, "submittedAt");
            case "updated" -> Sort.by(Sort.Direction.DESC, "updatedAt");
            default -> Sort.by(Sort.Direction.ASC, "submittedAt");
        };
        int safeSize = Math.max(1, Math.min(size, 100));
        int safePage = Math.max(0, page);
        List<ApplicationSummary> content = mongo.find(query.with(PageRequest.of(safePage, safeSize, order)), TechnicianApplication.class)
                .stream().map(TechnicianMapper::summary).toList();
        return new PageResponse<>(content, safePage, safeSize, total, (int) Math.ceil(total / (double) safeSize));
    }

    public StatsView stats() {
        currentUser.requireStaff();
        long submitted = count(TechnicianApplicationStatus.SUBMITTED);
        long review = count(TechnicianApplicationStatus.IN_REVIEW);
        long info = count(TechnicianApplicationStatus.INFO_REQUESTED);
        long approved = count(TechnicianApplicationStatus.APPROVED);
        long rejected = count(TechnicianApplicationStatus.REJECTED);
        return new StatsView(submitted + review + info + approved + rejected, submitted, review, info, approved, rejected);
    }

    public StaffApplicationView get(String id) {
        currentUser.requireStaff();
        TechnicianApplication app = load(id);
        return TechnicianMapper.staff(app, issues(app));
    }

    public StaffApplicationView decide(String id, Decision body) {
        User me = currentUser.requireStaff();
        if (body == null || body.decision() == null) {
            throw ApiException.badRequest("Choose a decision.");
        }
        TechnicianApplication app = load(id);
        TechnicianApplicationStatus from = app.getStatus();
        String message = clean(body.message(), 1000);
        String code = body.decision().trim().toUpperCase(Locale.ROOT);

        switch (code) {
            case "START_REVIEW" -> {
                require(from == TechnicianApplicationStatus.SUBMITTED, "Only a submitted application can be taken for review.");
                app.setStatus(TechnicianApplicationStatus.IN_REVIEW);
                app.setReviewerId(me.getId());
                app.setReviewerName(CurrentUser.fullName(me));
            }
            case "REQUEST_INFO" -> {
                require(from == TechnicianApplicationStatus.SUBMITTED || from == TechnicianApplicationStatus.IN_REVIEW,
                        "Changes can only be asked for on an application that is waiting or in review.");
                require(message != null, "Tell the applicant what to change.");
                app.setStatus(TechnicianApplicationStatus.INFO_REQUESTED);
            }
            case "REJECT" -> {
                require(!from.isFinalState() && from != TechnicianApplicationStatus.DRAFT, "This application cannot be rejected now.");
                require(message != null, "Give the applicant a reason.");
                app.setStatus(TechnicianApplicationStatus.REJECTED);
                app.setDecidedAt(LocalDateTime.now());
            }
            case "APPROVE" -> {
                require(DECIDERS.contains(me.getRole()), "Only an administrator, operations or finance can approve a technician.");
                require(from == TechnicianApplicationStatus.SUBMITTED || from == TechnicianApplicationStatus.IN_REVIEW,
                        "Only an application that is waiting or in review can be approved.");
                return approve(app, me, message, body.internalNote());
            }
            case "NOTE" -> {
                require(from != TechnicianApplicationStatus.DRAFT, "Notes can be added once the application has been sent.");
                require(clean(body.internalNote(), 1000) != null, "Write the note.");
                addNote(app, me, body.internalNote());
                return TechnicianMapper.staff(repository.save(app), issues(app));
            }
            default -> throw ApiException.badRequest("Unknown decision. Use START_REVIEW, REQUEST_INFO, REJECT, APPROVE or NOTE.");
        }

        if (app.getReviewerId() == null) {
            app.setReviewerId(me.getId());
            app.setReviewerName(CurrentUser.fullName(me));
        }
        app.setLatestReviewerMessage(message);
        addNote(app, me, body.internalNote());
        event(app, app.getStatus(), message != null ? message : app.getStatus().getDescription(), me, false);
        TechnicianApplication saved = repository.save(app);

        if (app.getStatus() == TechnicianApplicationStatus.REJECTED) {
            audit.event(SecurityEventType.TECHNICIAN_REJECTED).user(saved.getApplicantId()).actor(me.getId())
                    .client(RequestAttributes.currentClient())
                    .target("TECHNICIAN_APPLICATION", saved.getId(), saved.getApplicationNumber())
                    .reason(message == null ? "Application rejected" : message)
                    .write();
        }
        emails.decided(saved, message);
        return TechnicianMapper.staff(saved, issues(saved));
    }

    public DownloadedFile downloadForStaff(String id, String documentId) {
        currentUser.requireStaff();
        return download(load(id), documentId);
    }

    private StaffApplicationView approve(TechnicianApplication app, User staff, String message, String internalNote) {
        List<String> problems = issues(app);
        if (!problems.isEmpty()) {
            throw ApiException.unprocessable("The application is no longer complete.", problems);
        }
        User applicant = userRepository.findById(app.getApplicantId())
                .orElseThrow(() -> ApiException.notFound("The applicant's account no longer exists."));
        if (!applicant.isActive() || applicant.isArchived()) {
            throw ApiException.conflict("The applicant's account is not active.");
        }
        if (applicant.getRole() == Role.TECHNICIAN) {
            throw ApiException.conflict("This account is already a Technician account.");
        }
        if (applicant.getRole() != Role.CLIENT) {
            throw ApiException.conflict("Only a Client account can become a technician. This account is " + applicant.getRole() + ".");
        }

        TechnicianProfile profile = profiles.findByUserId(applicant.getId()).orElseGet(TechnicianProfile::new);
        profile.setUserId(applicant.getId());
        profile.setHeadline(app.getHeadline());
        profile.setBio(app.getBio());
        profile.setBusinessName(app.getBusinessName());
        profile.setYearsExperience(app.getYearsExperience());
        profile.setCategories(new ArrayList<>(app.getCategories()));
        profile.setSkills(new ArrayList<>(app.getSkills()));
        profile.setBaseLatitude(app.getBaseLatitude());
        profile.setBaseLongitude(app.getBaseLongitude());
        profile.setBaseAddress(app.getBaseAddress());
        profile.setCity(app.getCity());
        profile.setCountry(app.getCountry());
        profile.setServiceRadiusKm(app.getServiceRadiusKm());
        profile.setCallOutFee(app.getCallOutFee());
        profile.setHourlyRate(app.getHourlyRate());
        profile.setCurrency(app.getCurrency());
        profile.setAvailability(AvailabilityStatus.AVAILABLE);
        profile.setSourceApplicationId(app.getId());
        profiles.save(profile);

        Role previous = applicant.getRole();
        applicant.setRole(Role.TECHNICIAN);
        userRepository.save(applicant);

        app.setStatus(TechnicianApplicationStatus.APPROVED);
        app.setDecidedAt(LocalDateTime.now());
        app.setLatestReviewerMessage(message);
        if (app.getReviewerId() == null) {
            app.setReviewerId(staff.getId());
            app.setReviewerName(CurrentUser.fullName(staff));
        }
        addNote(app, staff, internalNote);
        event(app, TechnicianApplicationStatus.APPROVED, "Approved. Your account is now a Technician account.", staff, false);

        TechnicianApplication saved;
        try {
            saved = repository.save(app);
        } catch (RuntimeException e) {
            // The role must not change when the decision could not be recorded
            applicant.setRole(previous);
            userRepository.save(applicant);
            throw e;
        }

        // The auth filter reads the user from Redis first, so drop the stale copy now
        try {
            redisTemplate.delete("user:" + applicant.getId());
        } catch (RuntimeException e) {
            log.warn("Could not clear the cached user {}: {}", applicant.getId(), e.getMessage());
        }

        audit.event(SecurityEventType.TECHNICIAN_APPROVED).severity(SecuritySeverity.WARNING)
                .user(applicant.getId()).actor(staff.getId())
                .client(RequestAttributes.currentClient())
                .target("TECHNICIAN_APPLICATION", saved.getId(), saved.getApplicationNumber())
                .reason(message != null ? message : "Application approved")
                .detail("previousRole", previous.name()).detail("newRole", Role.TECHNICIAN.name())
                .write();
        log.info("User {} became a technician, approved by {} (application {})", applicant.getId(), staff.getId(), saved.getApplicationNumber());
        emails.decided(saved, message);
        return TechnicianMapper.staff(saved, List.of());
    }

    // ------------------------------------------------------------------
    // Rules
    // ------------------------------------------------------------------

    /** Why this account may not apply, or null when it may. */
    private String ineligibleReason(User user) {
        if (user.getRole() == Role.TECHNICIAN) {
            return "Your account is already a Technician account.";
        }
        if (user.getRole() != Role.CLIENT) {
            return "Only a client account can apply to become a technician. Use a separate account for technician work.";
        }
        return ineligibleReasonForSubmit(user);
    }

    private String ineligibleReasonForSubmit(User user) {
        List<String> missing = ProfileService.missingItems(user);
        if (!missing.isEmpty()) {
            return "Complete your profile first. Still needed: " + String.join(", ", missing)
                    + ". Technicians are identified, so a verified ID is required.";
        }
        return null;
    }

    /** What is still missing before the application can be submitted. Empty means ready. */
    static List<String> issues(TechnicianApplication a) {
        List<String> out = new ArrayList<>();
        if (a.getCategories() == null || a.getCategories().isEmpty()) {
            out.add("Choose at least one kind of work you do.");
        }
        if (a.getSkills() == null || a.getSkills().isEmpty()) {
            out.add("Add at least one skill.");
        }
        if (a.getBio() == null || a.getBio().trim().length() < MIN_BIO) {
            out.add("Describe your work and experience in at least " + MIN_BIO + " characters.");
        }
        if (a.getYearsExperience() == null) {
            out.add("Say how many years of experience you have.");
        }
        boolean hasPoint = a.getBaseLatitude() != null && a.getBaseLongitude() != null;
        boolean hasPlace = a.getCity() != null && !a.getCity().isBlank() && a.getCountry() != null && !a.getCountry().isBlank();
        if (!hasPoint && !hasPlace) {
            out.add("Say where you work: pick your base on the map, or enter your city and country.");
        }
        if (a.getServiceRadiusKm() == null) {
            out.add("Say how far from your base you are willing to travel.");
        }
        boolean proof = a.getDocuments() != null && a.getDocuments().stream().anyMatch(d -> d.getType().isProof());
        if (!proof) {
            out.add("Attach at least one proof of your work: a certificate, a licence, a reference letter or photos of your work.");
        }
        if (!a.isTermsAccepted()) {
            out.add("Accept the technician terms.");
        }
        return out;
    }

    private void apply(TechnicianApplication app, ApplicationForm f, User user) {
        app.setApplicantName(CurrentUser.fullName(user));
        app.setApplicantEmail(user.getEmail());
        app.setApplicantPhone(user.getPhoneNumber());
        if (f == null) {
            return;
        }
        if (f.categories() != null) {
            app.setCategories(new ArrayList<>(new LinkedHashSet<>(f.categories())));
        }
        if (f.skills() != null) {
            app.setSkills(cleanSkills(f.skills()));
        }
        if (f.headline() != null) {
            app.setHeadline(clean(f.headline(), 80));
        }
        if (f.bio() != null) {
            app.setBio(clean(f.bio(), 1500));
        }
        if (f.yearsExperience() != null) {
            if (f.yearsExperience() < 0 || f.yearsExperience() > 70) {
                throw ApiException.badRequest("Years of experience must be between 0 and 70.");
            }
            app.setYearsExperience(f.yearsExperience());
        }
        if (f.businessName() != null) {
            app.setBusinessName(clean(f.businessName(), 80));
        }
        if (f.baseLatitude() != null || f.baseLongitude() != null) {
            if (f.baseLatitude() == null || f.baseLongitude() == null
                    || f.baseLatitude() < -90 || f.baseLatitude() > 90 || f.baseLongitude() < -180 || f.baseLongitude() > 180) {
                throw ApiException.badRequest("That map position is not valid.");
            }
            app.setBaseLatitude(f.baseLatitude());
            app.setBaseLongitude(f.baseLongitude());
        }
        if (f.baseAddress() != null) {
            app.setBaseAddress(clean(f.baseAddress(), 200));
        }
        if (f.city() != null) {
            app.setCity(clean(f.city(), 80));
        }
        if (f.country() != null) {
            app.setCountry(clean(f.country(), 80));
        }
        if (f.serviceRadiusKm() != null) {
            if (f.serviceRadiusKm() < 1 || f.serviceRadiusKm() > 500) {
                throw ApiException.badRequest("The distance you travel must be between 1 and 500 km.");
            }
            app.setServiceRadiusKm(f.serviceRadiusKm());
        }
        if (f.callOutFee() != null) {
            app.setCallOutFee(money(f.callOutFee(), "call-out fee"));
        }
        if (f.hourlyRate() != null) {
            app.setHourlyRate(money(f.hourlyRate(), "hourly rate"));
        }
        if (f.currency() != null) {
            String c = clean(f.currency(), 8);
            app.setCurrency(c == null ? null : c.toUpperCase(Locale.ROOT));
        }
        if (f.termsAccepted() != null) {
            app.setTermsAccepted(f.termsAccepted());
            app.setConsentedAt(f.termsAccepted() ? LocalDateTime.now() : null);
        }
    }

    /** Skills typed in by the person: trimmed, no duplicates, at most 25. */
    public static List<TechnicianSkill> cleanSkills(List<SkillInput> input) {
        List<TechnicianSkill> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (SkillInput s : input) {
            String name = s == null ? null : clean(s.name(), 40);
            if (name == null || !seen.add(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            Integer years = s.years();
            if (years != null && (years < 0 || years > 70)) {
                years = null;
            }
            out.add(new TechnicianSkill(name, s.level() == null ? SkillLevel.INTERMEDIATE : s.level(), years));
        }
        if (out.size() > MAX_SKILLS) {
            throw ApiException.badRequest("You can list up to " + MAX_SKILLS + " skills.");
        }
        return out;
    }

    private static BigDecimal money(BigDecimal value, String label) {
        if (value.signum() < 0 || value.compareTo(new BigDecimal("100000000")) > 0) {
            throw ApiException.badRequest("The " + label + " is not valid.");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ApplicationView view(TechnicianApplication app) {
        return TechnicianMapper.application(app, app.getStatus().isApplicantEditable() ? issues(app) : List.of());
    }

    private TechnicianApplication openOrNew(User user) {
        TechnicianApplication latest = repository.findFirstByApplicantIdOrderByCreatedAtDesc(user.getId()).orElse(null);
        if (latest != null && latest.getStatus().isOpen()) {
            return latest;
        }
        String reason = ineligibleReason(user);
        if (reason != null) {
            throw ApiException.conflict(reason);
        }
        TechnicianApplication app = new TechnicianApplication();
        app.setApplicationNumber(numbers.nextTechnician());
        app.setApplicantId(user.getId());
        app.setApplicantEmail(user.getEmail());
        app.setApplicantName(CurrentUser.fullName(user));
        app.setApplicantPhone(user.getPhoneNumber());
        app.setStatus(TechnicianApplicationStatus.DRAFT);
        return app;
    }

    private TechnicianApplication latestOwned(User user) {
        return repository.findFirstByApplicantIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> ApiException.notFound("You have not started a technician application."));
    }

    private TechnicianApplication load(String id) {
        return repository.findById(id).orElseThrow(() -> ApiException.notFound("Application not found."));
    }

    private void requireEditable(TechnicianApplication app) {
        if (!app.getStatus().isApplicantEditable()) {
            throw ApiException.conflict("This application is \"" + app.getStatus().getLabel() + "\" and cannot be changed now.");
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw ApiException.conflict(message);
        }
    }

    private TechnicianDocument findDocument(TechnicianApplication app, String id) {
        return app.getDocuments().stream().filter(d -> d.getId().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Document not found."));
    }

    private DownloadedFile download(TechnicianApplication app, String documentId) {
        TechnicianDocument doc = findDocument(app, documentId);
        if (doc.getStorageKey() == null) {
            throw ApiException.notFound("This file is no longer available. Please upload it again.");
        }
        return new DownloadedFile(doc.getOriginalFileName(), doc.getMimeType(), storage.download(doc.getStorageKey()));
    }

    private void ensureFolder(TechnicianApplication app) {
        if (app.getStorageFolder() != null) {
            return;
        }
        StoredFolder folder = storage.createApplicationFolder(app.getApplicationNumber() + " " + app.getApplicantName());
        app.setStorageFolder(folder.id());
    }

    private void event(TechnicianApplication app, TechnicianApplicationStatus status, String message, User actor, boolean byApplicant) {
        TechnicianApplicationEvent e = new TechnicianApplicationEvent();
        e.setStatus(status);
        e.setMessage(message);
        e.setByApplicant(byApplicant);
        if (actor != null) {
            e.setActorName(CurrentUser.fullName(actor));
            e.setActorRole(actor.getRole() == null ? null : actor.getRole().name());
        }
        app.getEvents().add(e);
    }

    private void addNote(TechnicianApplication app, User author, String text) {
        String cleaned = clean(text, 2000);
        if (cleaned == null) {
            return;
        }
        ReviewNote note = new ReviewNote();
        note.setAuthorId(author.getId());
        note.setAuthorName(CurrentUser.fullName(author));
        note.setAuthorRole(author.getRole() == null ? null : author.getRole().name());
        note.setText(cleaned);
        app.getNotes().add(note);
    }

    private long count(TechnicianApplicationStatus status) {
        return mongo.count(Query.query(Criteria.where("status").is(status)), TechnicianApplication.class);
    }

    static String clean(String value, int max) {
        if (value == null) {
            return null;
        }
        String v = value.trim().replaceAll("\\s+", " ");
        if (v.isEmpty()) {
            return null;
        }
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
