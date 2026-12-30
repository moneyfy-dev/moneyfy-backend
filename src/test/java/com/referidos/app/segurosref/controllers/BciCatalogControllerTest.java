package com.referidos.app.segurosref.controllers;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.referidos.app.segurosref.integrations.bci.clients.*;
import com.referidos.app.segurosref.integrations.bci.pojos.BCITokenCreatePojo;
class BciCatalogControllerTest {
    @Test void validatesRegionAndProjectsCatalogWithoutCredentialsOrEmission() {
        var auth=mock(BCIAuthClient.class);var client=mock(BCIProposalClient.class);
        var token=new BCITokenCreatePojo();token.setToken("fixture");token.setInternalErrorCode(-1);when(auth.createToken()).thenReturn(token);
        when(client.regions("fixture")).thenReturn(List.of(Map.of("id",13,"name","Metropolitana")));
        when(client.communes("fixture",13)).thenReturn(List.of(Map.of("id",292,"name","Quinta Normal")));
        var controller=new BciCatalogController(auth,client);
        assertEquals(200,controller.regions().getStatusCode().value());
        assertEquals(200,controller.communes(13).getStatusCode().value());
        assertEquals(400,controller.communes(99).getStatusCode().value());
        assertEquals(400,controller.communes(0).getStatusCode().value());
        verify(client,never()).submit(anyString(),any());
    }
    @Test void providerFailureDoesNotReturnSecretsOrFakeCatalog() {
        var auth=mock(BCIAuthClient.class);var client=mock(BCIProposalClient.class);
        when(auth.createToken()).thenThrow(new IllegalStateException("private diagnostic"));
        var result=new BciCatalogController(auth,client).regions();
        assertEquals(424,result.getStatusCode().value());assertFalse(result.getBody().toString().contains("private diagnostic"));verifyNoInteractions(client);
    }
}
