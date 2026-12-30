package com.referidos.app.segurosref.requests;

/** Region/commune IDs belong to BCI; contractor contacts default to the stored buyer. */
public record BciProposalDetails(Integer regionId, Integer communeId, String contractorAddress,
        String insuredPhone, String insuredEmail, String contractorPhone, String contractorEmail) {
    public BciProposalDetails(Integer regionId, Integer communeId, String contractorAddress,
            String insuredPhone, String insuredEmail) {
        this(regionId, communeId, contractorAddress, insuredPhone, insuredEmail, null, null);
    }
}
