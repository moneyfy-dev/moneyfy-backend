package com.referidos.app.segurosref.integrations.bci.diagnostics;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

class BciHttpEvidenceTest {
    @TempDir Path directory;
    private HttpServer server;
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach void setup() throws Exception {
        Files.writeString(directory.resolve("ENABLED"), "enabled");
        authorize("test@example.invalid", "run-test");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            boolean auth = exchange.getRequestURI().getPath().endsWith("/GenerarToken");
            String body = auth ? "opaque-auth-response-secret"
                    : "{\"ok\":true,\"sessionToken\":\"nested-response-secret\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("Set-Cookie", "secret-cookie");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
    }

    @AfterEach void cleanup() {
        server.stop(0);
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private void authorize(String email, String run) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email, null, AuthorityUtils.createAuthorityList("ROLE_USER")));
        var request = new MockHttpServletRequest();
        request.addHeader(BciHttpEvidence.RUN_HEADER, run);
        request.addHeader("X-Moneyfy-Diagnostic-Case", "BCI-V2-01");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private BciHttpEvidence evidence(boolean enabled) {
        return new BciHttpEvidence(enabled, "run-test", "test@example.invalid", directory.toString());
    }

    private String url(String endpoint) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + endpoint;
    }

    private List<Path> files() throws Exception {
        try (var stream = Files.list(directory)) {
            return stream.filter(path -> path.toString().endsWith(".json")).toList();
        }
    }

    @Test void recordsTimesButRemovesSecretsBeforePersistenceAndPreservesBusinessBody() throws Exception {
        String rawToken = evidence(true).client().postForObject(url("/GenerarToken"),
                java.util.Map.of("str_Usuario", "secret-user", "str_Clave", "secret-password"), String.class);
        assertEquals("opaque-auth-response-secret", rawToken);
        var headers = new HttpHeaders();
        headers.setBearerAuth("secret-bearer");
        String businessBody = evidence(true).client().postForObject(url("/DatosVehiculo?str_Patente=TEST12"),
                new HttpEntity<>(java.util.Map.of("ppu", "TEST12"), headers), String.class);
        assertTrue(businessBody.contains("nested-response-secret"));
        assertEquals(2, files().size());
        for (var file : files()) {
            String stored = Files.readString(file);
            for (String secret : List.of("secret-user", "secret-password", "opaque-auth-response-secret",
                    "secret-bearer", "nested-response-secret", "secret-cookie")) assertFalse(stored.contains(secret));
            JsonNode entry = json.readTree(stored);
            assertEquals(200, entry.get("httpStatus").asInt());
            assertTrue(entry.get("elapsedMs").asDouble() > 0);
            assertNotNull(entry.get("startedAtUtc"));
            assertEquals("BCI-V2-01", entry.get("caseId").asText());
        }
    }

    @Test void disabledRecorderDoesNotWrite() throws Exception {
        evidence(false).client().postForObject(url("/Tarificar"), null, String.class);
        assertTrue(files().isEmpty());
    }

    @Test void anotherUserOrRunDoesNotWrite() throws Exception {
        authorize("other@example.invalid", "run-test");
        evidence(true).client().postForObject(url("/Tarificar"), null, String.class);
        authorize("test@example.invalid", "another-run");
        evidence(true).client().postForObject(url("/Tarificar"), null, String.class);
        assertTrue(files().isEmpty());
    }

    @Test void removingMarkerDisablesCaptureImmediatelyWithoutRestart() throws Exception {
        Files.delete(directory.resolve("ENABLED"));
        evidence(true).client().postForObject(url("/Tarificar"), null, String.class);
        assertTrue(files().isEmpty());
    }

    @Test void anonymousOrNonBciRequestsAreNotCaptured() throws Exception {
        SecurityContextHolder.clearContext();
        evidence(true).client().postForObject(url("/Tarificar"), null, String.class);
        authorize("test@example.invalid", "run-test");
        evidence(true).client().postForObject(url("/other-provider"), null, String.class);
        assertTrue(files().isEmpty());
    }
}
