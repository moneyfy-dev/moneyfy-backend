package com.referidos.app.segurosref.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.referidos.app.segurosref.requests.CompleteBciQuoteRequest;
import com.referidos.app.segurosref.services.BciQuoteDetailsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequiredArgsConstructor
@RequestMapping("/quoter/bci/details")
@PreAuthorize("hasRole('USER')")
@Tag(name = "BCI quotation details")
public class BciQuoteDetailsController {
    private final BciQuoteDetailsService service;

    @GetMapping
    @Operation(summary = "Read BCI completion requirements for an owned quotation",
        description = "Returns saved fields, conditional requirements and remaining steps. Does not emit proposals.")
    public ResponseEntity<?> get(@RequestParam String quoterId, Authentication auth) {
        return service.get(quoterId, auth.getPrincipal().toString());
    }

    @PutMapping
    @Operation(summary = "Save missing BCI quotation data",
        description = "Partial merge: omitted/null fields retain saved values. Invalid supplied values are rejected. Does not tariff, emit, send emails or create commissions.")
    public ResponseEntity<?> complete(@RequestBody CompleteBciQuoteRequest request, Authentication auth) {
        return service.complete(request, auth.getPrincipal().toString());
    }
}
