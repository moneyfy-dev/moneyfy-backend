package com.referidos.app.segurosref.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.referidos.app.segurosref.services.BciProposalStatusService;
import io.swagger.v3.oas.annotations.Operation;

@RestController
@RequiredArgsConstructor
@RequestMapping("/quoter/bci/proposal")
@PreAuthorize("hasRole('USER')")
public class BciProposalStatusController {
    private final BciProposalStatusService service;

    @GetMapping
    @Operation(summary = "Recover an owned BCI proposal from persisted results without submitting it again")
    public ResponseEntity<?> get(@RequestParam String quoterId, Authentication auth) {
        return service.get(quoterId, auth.getPrincipal().toString());
    }
}
