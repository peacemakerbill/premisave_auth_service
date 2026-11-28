package com.premisave.auth.entity;

import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/** A customer's rating of one finished job. One per job. */
@Data
@Document(collection = "technician_ratings")
public class TechnicianRating {

    @Id
    private String id;
    private String technicianId;
    private String jobId;
    private String raterId;
    private String raterName;
    private int stars;
    private String comment;

    @CreatedDate
    private LocalDateTime createdAt;
}
