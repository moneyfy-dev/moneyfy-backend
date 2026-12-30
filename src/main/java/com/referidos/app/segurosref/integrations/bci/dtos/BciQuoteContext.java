package com.referidos.app.segurosref.integrations.bci.dtos;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Server-owned tariff evidence. Kept in Mongo, excluded from user responses. */
public record BciQuoteContext(String quotationId, String purchaserRut, String ownerRut,
        Integer paymentMethod, LocalDateTime obtainedAt, String expiresAt, String plate,
        String brand, String model, String year, List<Option> options, Integer ownerAge, String sourceBaseUrl) {
    public BciQuoteContext(String quotationId, String purchaserRut, String ownerRut, Integer paymentMethod,
            LocalDateTime obtainedAt, String expiresAt, String plate, String brand, String model, String year,
            List<Option> options) {
        this(quotationId, purchaserRut, ownerRut, paymentMethod, obtainedAt, expiresAt, plate, brand, model, year,
                options, null, null);
    }
    public record Option(Integer productId, Integer deductibleId, String deductibleDescription,
            Integer installments, BigDecimal grossPriceUF, BigDecimal monthlyPriceUF) { }
}
