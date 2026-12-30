package com.referidos.app.segurosref.controllers;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import lombok.RequiredArgsConstructor;
import com.referidos.app.segurosref.services.FdiTerritoryService;
import com.referidos.app.segurosref.helpers.ResponseHelper;
@RestController
@RequestMapping("/locations/fdi")
@PreAuthorize("hasRole('USER')")
@RequiredArgsConstructor
public class FdiTerritoryController {
    private final FdiTerritoryService service;
    @GetMapping("/regions") public ResponseEntity<?> regions() {
        try{return ResponseHelper.ok("Regiones FID",Map.of("regions",service.regions()));}
        catch(RuntimeException e){return ResponseEntity.status(503).body(Map.of("message","No se pudo consultar el catalogo de regiones FID"));}
    }
    @GetMapping("/communes") public ResponseEntity<?> communes(@RequestParam String regionCode) {
        try{return ResponseHelper.ok("Comunas FID",Map.of("communes",service.communes(regionCode)));}
        catch(IllegalArgumentException e){return ResponseHelper.preconditionMap("Region no valida",Map.of("regionCode",e.getMessage()));}
        catch(RuntimeException e){return ResponseEntity.status(503).body(Map.of("message","No se pudo consultar el catalogo de comunas FID"));}
    }
}
