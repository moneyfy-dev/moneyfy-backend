package com.referidos.app.segurosref.requests;

/** Null fields preserve the data already stored. Empty supplied strings are invalid. */
public record CompleteBciQuoteRequest(String quoterId, BciTariffDetails bciTariff,
        BciProposalDetails bciProposal) { }
