package com.referidos.app.segurosref.integrations.bci;

import java.util.Locale;

public record BciRut(int number, String dv) {
    public static BciRut parse(String value) {
        String normalized = value == null ? "" : value.replace(".", "").replace("-", "").strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[1-9][0-9]{5,7}[0-9K]")) {
            throw new IllegalArgumentException("RUT BCI invalido");
        }
        int number = Integer.parseInt(normalized.substring(0, normalized.length() - 1));
        int remainder = number, multiplier = 2, sum = 0;
        while (remainder > 0) {
            sum += remainder % 10 * multiplier;
            remainder /= 10;
            multiplier = multiplier == 7 ? 2 : multiplier + 1;
        }
        int check = 11 - sum % 11;
        String dv = check == 11 ? "0" : check == 10 ? "K" : String.valueOf(check);
        if (!normalized.endsWith(dv)) throw new IllegalArgumentException("DV BCI invalido");
        return new BciRut(number, dv);
    }

    public String canonical() { return number + "-" + dv; }
}
