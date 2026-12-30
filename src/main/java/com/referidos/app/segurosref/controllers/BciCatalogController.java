package com.referidos.app.segurosref.controllers;

import lombok.RequiredArgsConstructor;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.referidos.app.segurosref.helpers.ResponseHelper;
import com.referidos.app.segurosref.integrations.bci.clients.BCIAuthClient;
import com.referidos.app.segurosref.integrations.bci.clients.BCIProposalClient;
import io.swagger.v3.oas.annotations.Operation;

@RestController
@RequiredArgsConstructor
@RequestMapping("/quoter/bci")
@PreAuthorize("hasRole('USER')")
public class BciCatalogController {
    private final BCIAuthClient auth;
    private final BCIProposalClient client;

    @GetMapping("/regions")
    @Operation(summary = "BCI region IDs and names for the contracting form")
    public ResponseEntity<?> regions() {
        try { return ResponseHelper.ok("regiones BCI", Map.of("regions", client.regions(token()))); }
        catch (RuntimeException e) { return ResponseHelper.failedDependency("No fue posible cargar las regiones. Intenta consultar nuevamente", "BCI_CATALOG_UNAVAILABLE"); }
    }

    @GetMapping("/communes")
    @Operation(summary = "BCI commune IDs and names for a BCI region")
    public ResponseEntity<?> communes(@RequestParam int regionId) {
        if (regionId <= 0) return ResponseHelper.badRequest("Region invalida", null);
        try {
            String token = token();
            if (client.regions(token).stream().noneMatch(row -> Integer.valueOf(regionId).equals(row.get("id")))) {
                return ResponseHelper.badRequest("Region invalida", null);
            }
            return ResponseHelper.ok("comunas BCI", Map.of("communes", client.communes(token, regionId)));
        } catch (RuntimeException e) { return ResponseHelper.failedDependency("No fue posible cargar las comunas. Intenta consultar nuevamente", "BCI_CATALOG_UNAVAILABLE"); }
    }

    private String token() {
        var token = auth.createToken();
        if (token == null || token.hasError() || token.getToken() == null || token.getToken().isBlank()) {
            throw new IllegalStateException("BCI authentication unavailable");
        }
        return token.getToken();
    }
}
