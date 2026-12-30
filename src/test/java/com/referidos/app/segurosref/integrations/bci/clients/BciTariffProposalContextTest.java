package com.referidos.app.segurosref.integrations.bci.clients;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext;
import com.referidos.app.segurosref.integrations.bci.pojos.BCITokenCreatePojo;
import com.sun.net.httpserver.HttpServer;

class BciTariffProposalContextTest {
    private HttpServer server;
    private BCIQuotationClient client;
    private String sent;
    private int tariffState = 0;
    private String tariffs = "[{\"int_IdDeducible\":2,\"int_UfDeducible\":3,\"dec_ValorBrutoUfConInteres\":22,\"dec_ValorCuotaUf\":2}]";

    @BeforeEach void setup() throws Exception {
        var auth = mock(BCIAuthClient.class);
        var token = new BCITokenCreatePojo(); token.setToken("local-token"); token.setInternalErrorCode(-1);
        when(auth.createToken()).thenReturn(token);
        client = new BCIQuotationClient(auth);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/Tarificar", exchange -> {
            sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String payload = "{\"bool_Estado\":true,\"resultado\":{\"str_NroCotizacion\":\"" + "A".repeat(32)
                    + "\",\"dt_FinVigencia\":\"2027-01-20T00:00:00-03:00\",\"lst_Productos\":[{\"producto\":{\"int_Codigo_Producto\":22000653,"
                    + "\"int_CantidadCuotas\":11,\"nombreProducto\":\"Plan\"},\"lst_TarifaVehiculos\":[{\"estadoTarifa\":{\"codigo\":"
                    + tariffState + "},\"lst_Tarifa\":" + tariffs + "}]}]}}";
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        ReflectionTestUtils.setField(client, "bciBaseUrl", "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach void stop() { server.stop(0); }

    @Test void tariffUsesActualBuyerAndOwnerAndPreservesRawDeductibleId() throws Exception {
        Object[] result = client.quoteVehicle(4, 107, 2024, "11111111-1", "12345678-5", 42);
        assertEquals(-1, result[0]);
        var body = new ObjectMapper().readTree(sent);
        assertEquals(11111111, body.get("int_RutCliente").intValue());
        assertEquals(12345678, body.at("/Lst_Productos/0/Lst_Vehiculos/0/Propietario/Int_Rut").intValue());
        assertEquals(42, body.at("/Lst_Productos/0/Lst_Vehiculos/0/Propietario/Int_Edad").intValue());
        var context = (BciQuoteContext) result[3];
        assertEquals("11111111-1", context.purchaserRut());
        assertEquals("12345678-5", context.ownerRut());
        assertEquals(2, context.options().get(0).deductibleId());
        assertEquals("Deducible 3 UF", context.options().get(0).deductibleDescription());
        assertEquals(2, context.paymentMethod());
        assertEquals(42, context.ownerAge());
        assertEquals("http://127.0.0.1:" + server.getAddress().getPort(), context.sourceBaseUrl());
        assertEquals(11, context.options().get(0).installments());
    }

    @Test void businessError98WithNullPlansIsControlled() {
        tariffState = 98; tariffs = "null";
        assertEquals(44, client.quoteVehicle(4, 107, 2024, "11111111-1", "12345678-5", 42)[0]);
    }

    @Test void malformedRutDoesNotContactBci() {
        assertEquals(44, client.quoteVehicle(4, 107, 2024, "12345678-0", "12345678-5", 42)[0]);
        assertNull(sent);
    }

    @Test void missingAgeDoesNotUseAnInventedDefault() {
        assertEquals(44, client.quoteVehicle(4, 107, 2024, "12345678-5", "12345678-5", null)[0]);
        assertNull(sent);
    }
}
