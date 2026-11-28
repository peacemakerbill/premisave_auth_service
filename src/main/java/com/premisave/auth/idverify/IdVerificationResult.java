package com.premisave.auth.idverify;

import com.premisave.auth.enums.IdType;

import java.time.LocalDate;
import java.util.List;

/**
 * The answer to one verification. {@code status} is VERIFIED (saved on the profile), REJECTED (nothing was saved; the
 * failed checks say why) or NEEDS_NUMBER (everything else passed but the number could not be picked out with certainty,
 * so the person types it and sends again).
 */
public record IdVerificationResult(boolean verified, String status, String message, List<Check> checks, IdType idType,
                                   String idNumberMasked, LocalDate expiresAt, int attemptsLeftToday) {

    /** One thing that was looked at. {@code passed} false is a reason for rejection; {@code detail} says what to do. */
    public record Check(String code, String title, boolean passed, String detail) {
    }
}
