package com.referidos.app.segurosref.integrations.bci.clients;

import java.net.URI;
import java.util.Base64;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;
import com.referidos.app.segurosref.integrations.bci.requests.BCIProposalRequest;

@Component
public class BCIProposalClient {
    private final RestClient client;

    public BCIProposalClient(@Value("${bci.qa.base-url}") String baseUrl,
            @Value("${bci.proposal.connect-timeout-ms:5000}") int connectTimeout,
            @Value("${bci.proposal.read-timeout-ms:30000}") int readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        client = RestClient.builder().baseUrl(baseUrl.replaceAll("/+$", ""))
                .requestFactory(factory).build();
    }

    public void validateCommune(String token, Integer regionId, Integer communeId) {
        JsonNode regions = client.post().uri("/GetRegion").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve().body(JsonNode.class);
        if (!contains(regions, "regiones", regionId)) throw new IllegalArgumentException("Region BCI invalida");
        JsonNode communes = client.post().uri(builder -> builder.path("/GetComuna").queryParam("IdRegion", regionId).build())
                .header(HttpHeaders.AUTHORIZATION, bearer(token)).retrieve().body(JsonNode.class);
        if (!contains(communes, "comunas", communeId)) throw new IllegalArgumentException("Comuna BCI invalida para la region");
    }

    private boolean contains(JsonNode response, String array, Integer id) {
        if (response == null || !response.path("bool_Estado").isBoolean()
                || !response.path("bool_Estado").booleanValue()) return false;
        JsonNode rows = response.has("resultado") ? response.path("resultado").path(array) : response.path(array);
        if (!rows.isArray()) return false;
        for (JsonNode item : rows) {
            if (item.path("int_Id").isIntegralNumber() && item.path("int_Id").asInt() == id) return true;
        }
        return false;
    }

    /** Public catalog projection; never returns authentication or unrelated provider fields. */
    public java.util.List<java.util.Map<String, Object>> regions(String token) {
        JsonNode response = client.post().uri("/GetRegion").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .retrieve().body(JsonNode.class);
        return catalog(response, "regiones");
    }

    public java.util.List<java.util.Map<String, Object>> communes(String token, int regionId) {
        if (regionId <= 0) throw new IllegalArgumentException("Region BCI invalida");
        JsonNode response = client.post().uri(builder -> builder.path("/GetComuna").queryParam("IdRegion", regionId).build())
                .header(HttpHeaders.AUTHORIZATION, bearer(token)).retrieve().body(JsonNode.class);
        return catalog(response, "comunas");
    }

    private java.util.List<java.util.Map<String, Object>> catalog(JsonNode response, String name) {
        if (response == null || !response.path("bool_Estado").isBoolean() || !response.path("bool_Estado").booleanValue()) {
            throw new IllegalArgumentException("Catalogo BCI no disponible");
        }
        JsonNode rows = response.has("resultado") ? response.path("resultado").path(name) : response.path(name);
        if (!rows.isArray()) throw new IllegalArgumentException("Catalogo BCI no disponible");
        var result = new java.util.ArrayList<java.util.Map<String, Object>>();
        for (var row : rows) {
            if (row.path("int_Id").isIntegralNumber() && row.path("int_Id").canConvertToInt()
                    && row.path("int_Id").intValue() > 0 && row.path("str_Nombre").isTextual()
                    && !row.path("str_Nombre").textValue().isBlank()) {
                result.add(java.util.Map.of("id", row.path("int_Id").intValue(), "name", row.path("str_Nombre").textValue()));
            }
        }
        return result;
    }

    public BCIProposalResponse submit(String token, BCIProposalRequest request) {
        // No automatic retries: a lost response may already have generated a proposal.
        JsonNode body = client.post().uri("/Emitir/Propuesta").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(JsonNode.class);
        if (body == null) return null;
        // QA1 returns the official document/link inside resultado; retain the flat legacy contract.
        JsonNode result = body.has("resultado") ? body.path("resultado") : body;
        return new BCIProposalResponse(body.path("bool_Estado").isBoolean() ? body.path("bool_Estado").booleanValue() : null,
                result.path("str_Propuesta").isTextual() ? result.path("str_Propuesta").textValue() : null,
                result.path("str_LinkPago").isTextual() ? result.path("str_LinkPago").textValue() : null);
    }

    private String bearer(String token) {
        if (token == null || token.isBlank() || token.contains("\r") || token.contains("\n")) {
            throw new IllegalArgumentException("Token BCI ausente o invalido");
        }
        return "Bearer " + token;
    }

    public static boolean isComplete(BCIProposalResponse response) {
        if (response == null || !Boolean.TRUE.equals(response.accepted()) || response.proposalPdf() == null
                || response.proposalPdf().length() > 12_000_000 || response.paymentUrl() == null
                || response.paymentUrl().length() > 500) return false;
        try {
            URI link = URI.create(response.paymentUrl());
            String host = link.getHost() == null ? "" : link.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(link.getScheme()) || link.getUserInfo() != null
                    || !(host.equals("bciseguros.cl") || host.endsWith(".bciseguros.cl"))) return false;
            byte[] pdf = Base64.getDecoder().decode(response.proposalPdf());
            return pdf.length >= 5 && pdf[0] == '%' && pdf[1] == 'P' && pdf[2] == 'D' && pdf[3] == 'F' && pdf[4] == '-';
        } catch (IllegalArgumentException e) { return false; }
    }
}
