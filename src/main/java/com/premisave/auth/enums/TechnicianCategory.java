package com.premisave.auth.enums;

/** The kinds of work a technician can offer. A technician picks one or more. */
public enum TechnicianCategory {

    PLUMBING("Plumbing"),
    ELECTRICAL("Electrical"),
    CARPENTRY("Carpentry"),
    PAINTING("Painting and decorating"),
    MASONRY("Masonry and building"),
    ROOFING("Roofing"),
    TILING("Tiling and flooring"),
    WELDING("Welding and metalwork"),
    HVAC("Air conditioning and heating"),
    APPLIANCE_REPAIR("Appliance repair"),
    LOCKSMITH("Locks and security"),
    GLAZING("Glass and windows"),
    CLEANING("Cleaning"),
    PEST_CONTROL("Pest control"),
    GARDENING("Gardening and landscaping"),
    WATER_AND_SOLAR("Water tanks, pumps and solar"),
    GENERAL_HANDYMAN("General handyman"),
    OTHER("Other");

    private final String label;

    TechnicianCategory(String label) {
        this.label = label;
    }

    public String getLabel() { return label; }
}
