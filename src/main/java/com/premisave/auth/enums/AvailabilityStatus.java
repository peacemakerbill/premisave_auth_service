package com.premisave.auth.enums;

/** Whether a technician wants new work right now. The technician sets it. */
public enum AvailabilityStatus {

    AVAILABLE("Available", "Ready to take new jobs"),
    BUSY("Busy", "Working, can take a job later"),
    OFFLINE("Offline", "Not taking jobs");

    private final String label;
    private final String description;

    AvailabilityStatus(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }
}
