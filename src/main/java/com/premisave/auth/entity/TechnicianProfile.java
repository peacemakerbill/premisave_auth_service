package com.premisave.auth.entity;

import com.premisave.auth.enums.AvailabilityStatus;
import com.premisave.auth.enums.TechnicianCategory;
import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What customers see of a technician: trades, skills with levels, where they work, whether they are available and how
 * their work was rated. Created when an application is approved, then kept up to date by the technician.
 */
@Data
@Document(collection = "technician_profiles")
public class TechnicianProfile {

    @Id
    private String id;

    /** The account this profile belongs to. Unique. */
    private String userId;

    private String headline;
    private String bio;
    private String businessName;
    private Integer yearsExperience;
    private List<TechnicianCategory> categories = new ArrayList<>();
    private List<TechnicianSkill> skills = new ArrayList<>();

    // Where they work
    private Double baseLatitude;
    private Double baseLongitude;
    private String baseAddress;
    private String city;
    private String country;
    private Integer serviceRadiusKm;

    // Right now: the technician can share where they are, so customers see who is truly near
    private Double lastLatitude;
    private Double lastLongitude;
    private LocalDateTime lastLocationAt;

    private AvailabilityStatus availability = AvailabilityStatus.AVAILABLE;
    private String availabilityNote;

    private BigDecimal callOutFee;
    private BigDecimal hourlyRate;
    private String currency;

    // Reputation
    private double ratingAverage;
    private int ratingCount;
    private int jobsCompleted;

    private String sourceApplicationId;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;
}
