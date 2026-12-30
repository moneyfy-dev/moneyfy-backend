package com.referidos.app.segurosref.models;

import java.time.LocalDateTime;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;

/** _id provides an atomic reservation across processes for one BCI quotation. */
@Document("bci_proposal_attempts")
public record BciProposalAttempt(@Id String quotationId, String userId, String quoterId,
        String transactionId, String state, LocalDateTime createdAt, BCIProposalResponse response) {
    public BciProposalAttempt withResult(String nextState, BCIProposalResponse result) {
        return new BciProposalAttempt(quotationId, userId, quoterId, transactionId, nextState, createdAt, result);
    }
}
