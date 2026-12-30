package com.referidos.app.segurosref.requests;

/** Insured data required for BCI tariffing; never substitute the broker's identity. */
public record BciTariffDetails(String ownerRut, Integer ownerAge) { }
