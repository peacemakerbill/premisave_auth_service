package com.premisave.auth.enums;

/**
 * Lifecycle of a technician application.
 *
 *   DRAFT           the applicant is still filling it in
 *   SUBMITTED       waiting for a reviewer
 *   IN_REVIEW       a reviewer is checking the skills and documents
 *   INFO_REQUESTED  the applicant must fix or add something, then submit again
 *   APPROVED        the account is now a Technician account (final)
 *   REJECTED        not approved (final); a new application can be started
 *   WITHDRAWN       cancelled by the applicant (final)
 */
public enum TechnicianApplicationStatus {

    DRAFT("Draft", "You have started an application but have not submitted it yet.", "#6b7280", false, true),
    SUBMITTED("Submitted", "We have received your application and it is waiting for a reviewer.", "#2563eb", false, false),
    IN_REVIEW("In review", "A reviewer is checking your skills and documents.", "#d97706", false, false),
    INFO_REQUESTED("Action needed", "The reviewer needs something from you before the review can continue.", "#dc2626", false, true),
    APPROVED("Approved", "Your application was approved and your account is now a Technician account.", "#2a8f5e", true, false),
    REJECTED("Not approved", "Your application was not approved.", "#b91c1c", true, false),
    WITHDRAWN("Withdrawn", "This application was withdrawn.", "#6b7280", true, false);

    private final String label;
    private final String description;
    private final String color;
    private final boolean finalState;
    private final boolean applicantEditable;

    TechnicianApplicationStatus(String label, String description, String color, boolean finalState, boolean applicantEditable) {
        this.label = label;
        this.description = description;
        this.color = color;
        this.finalState = finalState;
        this.applicantEditable = applicantEditable;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }
    public String getColor() { return color; }
    public boolean isFinalState() { return finalState; }
    public boolean isApplicantEditable() { return applicantEditable; }
    public boolean isOpen() { return !finalState; }
}
