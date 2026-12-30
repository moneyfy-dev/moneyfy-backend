package com.referidos.app.segurosref.integrations.bci.clients;

import static org.junit.jupiter.api.Assertions.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;
import com.referidos.app.segurosref.integrations.bci.requests.BCIProposalRequest;
import com.sun.net.httpserver.HttpServer;

class BCIProposalClientTest {
    private HttpServer server;
    private BCIProposalClient client;
    private String method, authorization, body, query;
    private int httpStatus = 200;
    private boolean nestedCatalogs = true;
    private boolean catalogState = true;
    private String response;
    private final AtomicInteger submissions = new AtomicInteger();
    private final ObjectMapper json = new ObjectMapper();
    private final String pdf = Base64.getEncoder().encodeToString("%PDF-1.4\nlocal fixture".getBytes(StandardCharsets.UTF_8));

    @BeforeEach void setup() throws Exception {
        response = json.writeValueAsString(new BCIProposalResponse(true, pdf, "https://apigwp.bciseguros.cl/payment"));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ApiCotizadores/Emitir/Propuesta", exchange -> {
            submissions.incrementAndGet(); method = exchange.getRequestMethod();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(httpStatus, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.createContext("/ApiCotizadores/GetRegion", exchange -> {
            byte[] bytes = catalog("regiones", 13);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.createContext("/ApiCotizadores/GetComuna", exchange -> {
            query = exchange.getRequestURI().getQuery();
            byte[] bytes = catalog("comunas", 103);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        client = new BCIProposalClient("http://127.0.0.1:" + server.getAddress().getPort() + "/ApiCotizadores/", 1000, 1000);
    }

    @AfterEach void stop() { server.stop(0); }

    private byte[] catalog(String key, int id) throws java.io.IOException {
        var rows = java.util.List.of(java.util.Map.of("int_Id", id, "str_Nombre", id == 13 ? "Metropolitana" : "Quinta Normal"));
        return json.writeValueAsBytes(nestedCatalogs
                ? java.util.Map.of("bool_Estado", catalogState, "resultado", java.util.Map.of(key, rows))
                : java.util.Map.of("bool_Estado", catalogState, key, rows));
    }

    @Test void catalogProjectionContainsOnlyPublicIdAndName() {
        assertEquals(java.util.List.of(java.util.Map.of("id", 13, "name", "Metropolitana")), client.regions("fixture"));
        assertEquals(java.util.List.of(java.util.Map.of("id", 103, "name", "Quinta Normal")), client.communes("fixture", 13));
        assertEquals(0, submissions.get());
    }
    @Test void legacyFlatCatalogStillValidates() {
        nestedCatalogs = false;
        assertDoesNotThrow(() -> client.validateCommune("fresh-token", 13, 103));
    }
    @Test void rejectedNestedCatalogDoesNotAllowEmission() {
        catalogState = false;
        assertThrows(IllegalArgumentException.class, () -> client.validateCommune("fresh-token", 13, 103));
        assertEquals(0, submissions.get());
    }

    private BCIProposalRequest request() {
        return new BCIProposalRequest("A".repeat(32), 22000653, 2, 11, 2, "G",
                new BCIProposalRequest.Insured("Ana", "Perez Soto", 912345678, "ana@example.invalid"),
                new BCIProposalRequest.Contractor("Ana", "Perez Soto", 912345678, "ana@example.invalid", 12345678, "5", 103, "Calle 123"),
                new BCIProposalRequest.Vehicle("TEST12", "CHASIS", "MOTOR", "VERDE"));
    }

    @Test void usesPostBearerAndExactContractWithConfiguredBasePath() throws Exception {
        var result = client.submit("fresh-token", request());
        assertEquals("POST", method);
        assertEquals("Bearer fresh-token", authorization);
        assertEquals(json.valueToTree(request()), json.readTree(body));
        assertTrue(BCIProposalClient.isComplete(result));
        assertEquals(1, submissions.get());
    }

    @Test void catalogValidatesRegionAndCommuneMembership() {
        client.validateCommune("fresh-token", 13, 103);
        assertEquals("IdRegion=13", query);
        assertThrows(IllegalArgumentException.class, () -> client.validateCommune("fresh-token", 13, 999));
        assertThrows(IllegalArgumentException.class, () -> client.validateCommune("fresh-token", 99, 103));
        assertEquals(0, submissions.get());
    }

    @Test void http401DoesNotRetryEmission() {
        httpStatus = 401;
        assertThrows(RuntimeException.class, () -> client.submit("expired-token", request()));
        assertEquals(1, submissions.get());
    }

    @Test void serverErrorDoesNotRetryEmission() {
        httpStatus = 500;
        assertThrows(RuntimeException.class, () -> client.submit("fresh-token", request()));
        assertEquals(1, submissions.get());
    }

    @Test void falseBusinessStateIsNotSuccessEvenWithHttp200() throws Exception {
        response = json.writeValueAsString(new BCIProposalResponse(false, pdf, "https://apigwp.bciseguros.cl/payment"));
        assertFalse(BCIProposalClient.isComplete(client.submit("fresh-token", request())));
    }

    @Test void emptyOrMalformedResponseIsNotAcceptance() {
        response = "{}";
        assertFalse(BCIProposalClient.isComplete(client.submit("fresh-token", request())));
        response = "not-json";
        assertThrows(RuntimeException.class, () -> client.submit("fresh-token", request()));
    }

    @Test void rejectsMissingAndInjectedTokensBeforeSending() {
        assertThrows(IllegalArgumentException.class, () -> client.submit("", request()));
        assertThrows(IllegalArgumentException.class, () -> client.submit("token\r\nInjected: value", request()));
        assertEquals(0, submissions.get());
    }

    @Test void stringTrueIsNotAcceptedAsBoolean() {
        response = "{\"bool_Estado\":\"true\",\"str_Propuesta\":\"" + pdf + "\",\"str_LinkPago\":\"https://apigwp.bciseguros.cl/pay\"}";
        assertFalse(BCIProposalClient.isComplete(client.submit("fresh-token", request())));
    }

    @Test void linkAndDocumentMustBeValid() {
        assertFalse(BCIProposalClient.isComplete(new BCIProposalResponse(true, pdf, "javascript:alert(1)")));
        assertFalse(BCIProposalClient.isComplete(new BCIProposalResponse(true, pdf, "https://bciseguros.cl.attacker.invalid/pay")));
        assertFalse(BCIProposalClient.isComplete(new BCIProposalResponse(true, "not-base64", "https://apigwp.bciseguros.cl/pay")));
        assertFalse(BCIProposalClient.isComplete(new BCIProposalResponse(true, Base64.getEncoder().encodeToString("not-pdf".getBytes()), "https://apigwp.bciseguros.cl/pay")));
    }
    @Test void readsOfficialQa1EnvelopeWithoutChangingPdfOrPaymentUrl() throws Exception {
        String url = "https://apigw.qa.bciseguros.cl:8443/Apiventaasistida/Intencion/GenerarIntencionWsEmision?IndentificadorCot=fixture&Prefijo=CD2";
        response = json.writeValueAsString(java.util.Map.of("bool_Estado", true, "codigo", 200,
                "str_Mensaje", "OK", "resultado", java.util.Map.of("str_Propuesta", pdf, "str_LinkPago", url)));
        var result = client.submit("fresh-token", request());
        assertTrue(BCIProposalClient.isComplete(result));
        assertEquals(pdf, result.proposalPdf());
        assertEquals(url, result.paymentUrl());
        assertEquals(1, submissions.get());
    }

    @Test void envelopeCannotOverrideRejectedOrMalformedOuterState() throws Exception {
        for (Object state : java.util.List.of(false, "true")) {
            response = json.writeValueAsString(java.util.Map.of("bool_Estado", state,
                    "resultado", java.util.Map.of("str_Propuesta", pdf, "str_LinkPago", "https://bciseguros.cl/pay")));
            assertFalse(BCIProposalClient.isComplete(client.submit("fresh-token", request())));
        }
    }

    @Test void incompleteEnvelopeDoesNotMixWithUnrelatedRootFields() throws Exception {
        response = json.writeValueAsString(java.util.Map.of("bool_Estado", true, "str_Propuesta", pdf,
                "str_LinkPago", "https://bciseguros.cl/pay", "resultado", java.util.Map.of("str_Propuesta", pdf)));
        assertFalse(BCIProposalClient.isComplete(client.submit("fresh-token", request())));
    }

}
