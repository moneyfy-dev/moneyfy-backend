package com.referidos.app.segurosref.integrations.bci.dtos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BCIProposalResponse(@JsonProperty("bool_Estado") Boolean accepted,
        @JsonProperty("str_Propuesta") String proposalPdf,
        @JsonProperty("str_LinkPago") String paymentUrl) { }
