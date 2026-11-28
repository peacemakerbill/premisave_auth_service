package com.premisave.auth.entity;

import com.premisave.auth.enums.TechnicianApplicationStatus;
import com.premisave.auth.enums.TechnicianCategory;
import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A request by a CLIENT to become a TECHNICIAN and receive maintenance jobs from home owners and tenants.
 *
 * Name, email and phone are snapshots taken when the application is created. Identity is not repeated here: the
 * applicant's profile must already have a verified identity document.
 */
@Data
@Document(collection = "technician_applications")
public class TechnicianApplication {

    @Id
    private String id;

    /** Human friendly reference, for example TCA-2026-000123. */
    @Indexed(unique = true)
    private String applicationNumber;

    @Indexed
    private String applicantId;
    private String applicantEmail;
    private String applicantName;
    private String applicantPhone;

    @Indexed
    private TechnicianApplicationStatus status = TechnicianApplicationStatus.DRAFT;

    // The work
    private List<TechnicianCategory> categories = new ArrayList<>();
    private List<TechnicianSkill> skills = new ArrayList<>();
    private String headline;
    private String bio;
    private Integer yearsExperience;
    private String businessName;

    // Where they work
    private Double baseLatitude;
    private Double baseLongitude;
    private String baseAddress;
    private String city;
    private String country;
    private Integer serviceRadiusKm;

    // What they usually charge, optional. A job price is always agreed with the customer.
    private BigDecimal callOutFee;
    private BigDecimal hourlyRate;
    private String currency;

    private boolean termsAccepted;
    private LocalDateTime consentedAt;

    private List<TechnicianDocument> documents = new ArrayList<>();
    private List<TechnicianApplicationEvent> events = new ArrayList<>();
    private List<ReviewNote> notes = new ArrayList<>();
    private String storageFolder;

    // Review
    private String reviewerId;
    private String reviewerName;
    private String latestReviewerMessage;
    private int submissionCount;
    private LocalDateTime submittedAt;
    private LocalDateTime decidedAt;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;
}
