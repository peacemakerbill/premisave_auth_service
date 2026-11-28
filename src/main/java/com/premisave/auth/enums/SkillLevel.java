package com.premisave.auth.enums;

/** How good a technician says they are at one skill. */
public enum SkillLevel {

    BEGINNER("Beginner", "Learning, best for simple jobs"),
    INTERMEDIATE("Intermediate", "Does the work well on their own"),
    ADVANCED("Advanced", "Handles hard and unusual jobs"),
    EXPERT("Expert", "A master of the trade, others ask them");

    private final String label;
    private final String description;

    SkillLevel(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }
}
