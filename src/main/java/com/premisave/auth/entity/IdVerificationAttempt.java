package com.premisave.auth.entity;

import com.premisave.auth.enums.IdType;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One try at verifying an identity document. It records the outcome and which checks failed, never the picture and never
 * the document number. It limits how often one account may try, and it is kept for a year as an audit trail.
 */
@Data
@Document(collection = "id_verification_attempts")
public class IdVerificationAttempt {

    @Id
    private String id;

    private String userId;
    private IdType idType;

    /** VERIFIED, REJECTED or NEEDS_NUMBER. */
    private String outcome;

    /** Codes of the checks that did not pass, for example BLURRY or NAME_MISMATCH. */
    private List<String> failedChecks;

    private LocalDateTime at;
}
