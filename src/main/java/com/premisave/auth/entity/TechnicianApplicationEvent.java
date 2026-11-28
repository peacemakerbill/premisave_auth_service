package com.premisave.auth.entity;

import com.premisave.auth.enums.TechnicianApplicationStatus;
import lombok.Data;

import java.time.LocalDateTime;

/** One line of the application timeline, shown to the applicant. Internal remarks go in ReviewNote instead. */
@Data
public class TechnicianApplicationEvent {

    private TechnicianApplicationStatus status;
    private String message;
    private String actorName;
    private String actorRole;
    private boolean byApplicant;
    private LocalDateTime at = LocalDateTime.now();
}
