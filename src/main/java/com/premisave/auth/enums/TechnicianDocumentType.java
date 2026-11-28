package com.premisave.auth.enums;

/**
 * What a technician can attach to an application as proof of their work. At least one is needed; none is tied to one
 * country's certificates, so use whatever proves the skill where you work.
 */
public enum TechnicianDocumentType {

    TRADE_CERTIFICATE("Trade certificate", "A certificate or diploma from a training school or an apprenticeship.", true),
    TRADE_LICENCE("Trade licence or registration", "A licence or registration for your trade, if your country issues one.", true),
    REFERENCE_LETTER("Reference letter", "A letter from a past client, employer or foreman who can vouch for your work.", true),
    PORTFOLIO_PHOTO("Photo of your work", "Clear photos of jobs you have done. Up to six.", true),
    INSURANCE("Insurance or tool certificate", "Public liability insurance, or a safety certificate for your equipment. Optional.", false),
    OTHER("Other supporting document", "Anything else that helps the reviewer.", true);

    private final String label;
    private final String description;
    private final boolean allowsMultiple;

    TechnicianDocumentType(String label, String description, boolean allowsMultiple) {
        this.label = label;
        this.description = description;
        this.allowsMultiple = allowsMultiple;
    }

    public String getLabel() { return label; }
    public String getDescription() { return description; }
    public boolean isAllowsMultiple() { return allowsMultiple; }

    public int maxFiles() {
        return allowsMultiple ? (this == PORTFOLIO_PHOTO ? 6 : 3) : 1;
    }

    /** Types that count as proof of work for the "at least one" rule. */
    public boolean isProof() {
        return this != INSURANCE && this != OTHER;
    }
}
