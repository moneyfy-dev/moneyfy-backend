package com.referidos.app.segurosref.models;

import com.referidos.app.segurosref.requests.BciProposalDetails;

/** Private, quote-scoped completion data; never the broker's profile by inference. */
public record BciCompletionData(String ownerRut, Integer ownerAge, BciProposalDetails proposal) { }
