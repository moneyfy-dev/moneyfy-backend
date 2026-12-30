package com.referidos.app.segurosref.requests;

/** Region/commune IDs belong to BCI; contractor contacts default to the stored buyer. */
public record BciProposalDetails(Integer regionId, Integer communeId, String contractorAddress,
        String insuredPhone, String insuredEmail, String contractorPhone, String contractorEmail) {
    public BciProposalDetails(Integer regionId, Integer communeId, String contractorAddress,
            String insuredPhone, String insuredEmail) {
        this(regionId, communeId, contractorAddress, insuredPhone, insuredEmail, null, null);
    }
    /** Omitted fields keep quote-scoped saved values; supplied values still undergo issuance validation. */
    public BciProposalDetails overlay(BciProposalDetails supplied) {
        if (supplied == null) return this;
        return new BciProposalDetails(value(supplied.regionId, regionId), value(supplied.communeId, communeId),
                value(supplied.contractorAddress, contractorAddress), value(supplied.insuredPhone, insuredPhone),
                value(supplied.insuredEmail, insuredEmail), value(supplied.contractorPhone, contractorPhone),
                value(supplied.contractorEmail, contractorEmail));
    }
    private static <T> T value(T supplied, T saved) { return supplied == null ? saved : supplied; }
}
