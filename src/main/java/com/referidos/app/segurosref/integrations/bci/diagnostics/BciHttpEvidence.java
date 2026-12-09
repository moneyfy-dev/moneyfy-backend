package com.referidos.app.segurosref.integrations.bci.diagnostics;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.TextNode;

/** Opt-in trace of one authenticated test run. Secrets are removed before disk writes. */
@Component
public class BciHttpEvidence {
    public static final String RUN_HEADER = "X-Moneyfy-Diagnostic-Run";
    private final boolean enabled;
    private final String runId;
    private final String allowedEmail;
    private final Path directory;
    private final ObjectMapper json = new ObjectMapper();

    public BciHttpEvidence(@Value("${moneyfy.bci.evidence.enabled:false}") boolean enabled,
            @Value("${moneyfy.bci.evidence.run-id:}") String runId,
            @Value("${moneyfy.bci.evidence.allowed-email:}") String allowedEmail,
            @Value("${moneyfy.bci.evidence.directory:}") String directory) {
        this.enabled = enabled;
        this.runId = runId;
        this.allowedEmail = allowedEmail;
        this.directory = directory == null || directory.isBlank() ? null : Path.of(directory);
    }

    private boolean permitted() {
        if (!enabled || directory == null || !runId.matches("[A-Za-z0-9-]{1,80}")
                || allowedEmail.isBlank() || !Files.isRegularFile(directory.resolve("ENABLED"))) return false;
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !allowedEmail.equalsIgnoreCase(authentication.getName())
                || authentication.getAuthorities().stream().noneMatch(role -> "ROLE_USER".equals(role.getAuthority()))) return false;
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && runId.equals(attributes.getRequest().getHeader(RUN_HEADER));
    }

    public RestTemplate client() {
        if (!permitted()) return new RestTemplate();
        var client = new RestTemplate(new BufferingClientHttpRequestFactory(new SimpleClientHttpRequestFactory()));
        client.getInterceptors().add((request, body, execution) -> {
            if (!permitted() || !isBciEndpoint(request.getURI())) return execution.execute(request, body);
            var record = new LinkedHashMap<String, Object>();
            record.put("runId", runId);
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                String caseId = attributes.getRequest().getHeader("X-Moneyfy-Diagnostic-Case");
                if (caseId != null && caseId.matches("BCI-V2-[0-9]{2}")) record.put("caseId", caseId);
                record.put("moneyfyPath", attributes.getRequest().getRequestURI());
            }
            record.put("startedAtUtc", Instant.now().toString());
            record.put("method", request.getMethod().name());
            record.put("url", safeUrl(request.getURI()));
            record.put("requestHeaders", safeHeaders(request.getHeaders()));
            record.put("requestBody", safeBody(body, isAuth(request.getURI()), false));
            long started = System.nanoTime();
            try {
                var response = execution.execute(request, body);
                byte[] responseBody = response.getBody().readAllBytes();
                record.put("elapsedMs", Math.round((System.nanoTime() - started) / 1000.0) / 1000.0);
                record.put("httpStatus", response.getStatusCode().value());
                record.put("responseHeaders", safeHeaders(response.getHeaders()));
                record.put("responseBody", safeBody(responseBody, isAuth(request.getURI()), true));
                persist(record);
                return response; // Buffering factory allows the original business parser to read it again.
            } catch (IOException | RuntimeException error) {
                record.put("elapsedMs", Math.round((System.nanoTime() - started) / 1000.0) / 1000.0);
                record.put("errorClass", error.getClass().getSimpleName());
                persist(record);
                throw error;
            }
        });
        return client;
    }

    private boolean isBciEndpoint(URI uri) {
        return Set.of("GenerarToken", "DatosVehiculo", "Tarificar").stream()
                .anyMatch(name -> uri.getPath().endsWith("/" + name));
    }

    private boolean isAuth(URI uri) { return uri.getPath().endsWith("/GenerarToken"); }

    private String safeUrl(URI uri) {
        String query = uri.getRawQuery();
        query = query != null && query.matches("str_Patente=[A-Za-z0-9-]+") ? "?" + query : "";
        return uri.getScheme() + "://" + uri.getHost()
                + (uri.getPort() == -1 ? "" : ":" + uri.getPort()) + uri.getPath() + query;
    }

    private Map<String, String> safeHeaders(HttpHeaders headers) {
        var result = new LinkedHashMap<String, String>();
        for (String name : new String[] { "Content-Type", "Accept", "Content-Length" }) {
            if (headers.getFirst(name) != null) result.put(name, headers.getFirst(name));
        }
        if (headers.containsKey(HttpHeaders.AUTHORIZATION)) result.put("Authorization", "[OMITIDO]");
        return result;
    }

    private JsonNode safeBody(byte[] bytes, boolean authentication, boolean response) {
        if (authentication && response) return TextNode.valueOf("[RESPUESTA DE AUTENTICACION OMITIDA: TOKEN]");
        if (bytes.length == 0) return NullNode.instance;
        try {
            JsonNode node = json.readTree(new String(bytes, StandardCharsets.UTF_8));
            return redact(node, authentication);
        } catch (Exception error) {
            return TextNode.valueOf("[CUERPO NO JSON OMITIDO POR SEGURIDAD]");
        }
    }

    private JsonNode redact(JsonNode node, boolean authentication) {
        if (node == null) return NullNode.instance;
        if (node.isObject()) {
            var result = json.createObjectNode();
            node.fields().forEachRemaining(field -> {
                String key = field.getKey().toLowerCase(java.util.Locale.ROOT);
                boolean sensitive = authentication || key.matches(".*(token|password|clave|pwd|secret|authorization|cookie).*");
                result.set(field.getKey(), sensitive ? TextNode.valueOf("[OMITIDO]") : redact(field.getValue(), false));
            });
            return result;
        }
        if (node.isArray()) {
            var result = json.createArrayNode();
            node.forEach(value -> result.add(redact(value, authentication)));
            return result;
        }
        if (authentication) return TextNode.valueOf("[OMITIDO]");
        if (node.isTextual()) return TextNode.valueOf(node.asText().replaceAll(
                "[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}", "[TOKEN OMITIDO]"));
        return node;
    }

    private void persist(Map<String, Object> record) {
        // No fallback to application logs, and never write unredacted request/response bytes.
        try {
            Path file = directory.resolve("bci-" + runId + "-" + UUID.randomUUID() + ".json");
            byte[] bytes = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(record);
            try (var channel = Files.newByteChannel(file, Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                var buffer = java.nio.ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
            } catch (UnsupportedOperationException windows) {
                Files.write(file, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
        } catch (Exception ignored) {
            // A diagnostic storage error must not change quotation business behavior.
        }
    }
}
