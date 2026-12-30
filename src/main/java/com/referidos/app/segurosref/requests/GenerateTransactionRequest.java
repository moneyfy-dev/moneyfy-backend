package com.referidos.app.segurosref.requests;

public record GenerateTransactionRequest(
    String quoterId,
    BciProposalDetails bciProposal
) {
    public GenerateTransactionRequest(String quoterId) { this(quoterId, null); }
}
