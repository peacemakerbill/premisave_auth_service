package com.premisave.auth.dto;

import com.premisave.auth.enums.AvailabilityStatus;
import com.premisave.auth.enums.SkillLevel;
import com.premisave.auth.enums.TechnicianApplicationStatus;
import com.premisave.auth.enums.TechnicianCategory;
import com.premisave.auth.enums.TechnicianDocumentType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Everything the technician endpoints send and receive. */
public final class TechnicianDtos {

    private TechnicianDtos() {
    }

    // ---------------------------------------------------------------- requests

    public record SkillInput(String name, SkillLevel level, Integer years) {
    }

    /** The details of an application. Anything left out (null) is left as it was. */
    public record ApplicationForm(
            List<TechnicianCategory> categories,
            List<SkillInput> skills,
            String headline,
            String bio,
            Integer yearsExperience,
            String businessName,
            Double baseLatitude,
            Double baseLongitude,
            String baseAddress,
            String city,
            String country,
            Integer serviceRadiusKm,
            BigDecimal callOutFee,
            BigDecimal hourlyRate,
            String currency,
            Boolean termsAccepted) {
    }

    /** What a technician may change on their profile. Anything left out (null) is left as it was. */
    public record ProfileUpdate(
            List<TechnicianCategory> categories,
            String headline,
            String bio,
            String businessName,
            Integer yearsExperience,
            Double baseLatitude,
            Double baseLongitude,
            String baseAddress,
            String city,
            String country,
            Integer serviceRadiusKm,
            BigDecimal callOutFee,
            BigDecimal hourlyRate,
            String currency) {
    }

    public record AvailabilityInput(AvailabilityStatus status, String note) {
    }

    /** Where the technician is now. */
    public record LocationInput(Double latitude, Double longitude) {
    }

    /** START_REVIEW, REQUEST_INFO, REJECT, APPROVE or NOTE, with a message the applicant sees and an internal note only staff see. */
    public record Decision(String decision, String message, String internalNote) {
    }

    public record RatingInput(String jobId, String raterId, String raterName, int stars, String comment) {
    }

    // ---------------------------------------------------------------- options

    public record Option(String value, String label, String description) {
    }

    public record DocumentOption(String value, String label, String description, boolean allowsMultiple, int maxFiles, boolean proof) {
    }

    public record Limits(long maxFileBytes, String maxFileLabel, List<String> allowedMimeTypes, int maxDocuments) {
    }

    public record Meta(List<Option> categories, List<Option> skillLevels, List<DocumentOption> documentTypes, Limits limits,
                       List<Option> statuses, List<String> skillSuggestions) {
    }

    // ---------------------------------------------------------------- views

    public record SkillView(String name, SkillLevel level, String levelLabel, Integer years) {
    }

    public record DocumentView(String id, TechnicianDocumentType type, String typeLabel, String fileName, String mimeType,
                               long sizeBytes, String description, LocalDateTime uploadedAt) {
    }

    public record EventView(TechnicianApplicationStatus status, String statusLabel, String message, String actorName,
                            boolean byApplicant, LocalDateTime at) {
    }

    public record NoteView(String id, String authorName, String authorRole, String text, LocalDateTime at) {
    }

    public record ApplicationView(
            String id,
            String applicationNumber,
            TechnicianApplicationStatus status,
            String statusLabel,
            String statusDescription,
            String statusColor,
            boolean editable,
            boolean finalState,
            List<TechnicianCategory> categories,
            List<SkillView> skills,
            String headline,
            String bio,
            Integer yearsExperience,
            String businessName,
            Double baseLatitude,
            Double baseLongitude,
            String baseAddress,
            String city,
            String country,
            Integer serviceRadiusKm,
            BigDecimal callOutFee,
            BigDecimal hourlyRate,
            String currency,
            boolean termsAccepted,
            List<DocumentView> documents,
            List<EventView> events,
            String latestReviewerMessage,
            List<String> issues,
            LocalDateTime submittedAt,
            LocalDateTime decidedAt,
            LocalDateTime createdAt) {
    }

    /** What staff see: the application plus who applied and the internal notes. */
    public record StaffApplicationView(
            ApplicationView application,
            String applicantId,
            String applicantName,
            String applicantEmail,
            String applicantPhone,
            String reviewerName,
            List<NoteView> notes) {
    }

    public record ApplicationSummary(
            String id,
            String applicationNumber,
            TechnicianApplicationStatus status,
            String statusLabel,
            String statusColor,
            String applicantName,
            String applicantEmail,
            String applicantPhone,
            String city,
            String country,
            List<String> categories,
            int documentCount,
            String reviewerName,
            LocalDateTime submittedAt) {
    }

    public record MineResponse(boolean canApply, String reason, ApplicationView application) {
    }

    public record StatsView(long total, long awaitingReview, long inReview, long infoRequested, long approved, long rejected) {
    }

    /**
     * A technician as customers see them. Exact coordinates are never sent; {@code distanceKm} is filled in by a search
     * that knows where the customer is.
     */
    public record TechnicianView(
            String userId,
            String fullName,
            String profilePictureUrl,
            boolean identityVerified,
            String headline,
            String bio,
            String businessName,
            Integer yearsExperience,
            List<TechnicianCategory> categories,
            List<SkillView> skills,
            String city,
            String country,
            Integer serviceRadiusKm,
            AvailabilityStatus availability,
            String availabilityLabel,
            String availabilityNote,
            BigDecimal callOutFee,
            BigDecimal hourlyRate,
            String currency,
            double ratingAverage,
            int ratingCount,
            int jobsCompleted,
            Double distanceKm,
            boolean withinServiceArea,
            LocalDateTime memberSince) {
    }

    /** The technician's own view: the public one plus the exact base location. */
    public record MyTechnicianView(TechnicianView profile, Double baseLatitude, Double baseLongitude, String baseAddress,
                                   LocalDateTime lastLocationAt) {
    }

    public record ReviewView(String id, String raterName, int stars, String comment, LocalDateTime createdAt) {
    }
}
