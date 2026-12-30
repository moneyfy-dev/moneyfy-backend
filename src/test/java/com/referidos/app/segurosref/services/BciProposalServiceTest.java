package com.referidos.app.segurosref.services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.integrations.bci.BciProposalException;
import com.referidos.app.segurosref.integrations.bci.clients.*;
import com.referidos.app.segurosref.integrations.bci.dtos.*;
import com.referidos.app.segurosref.integrations.bci.pojos.BCITokenCreatePojo;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.repositories.BciProposalAttemptRepository;
import com.referidos.app.segurosref.requests.BciProposalDetails;

class BciProposalServiceTest {
    private final BCIAuthClient auth = mock(BCIAuthClient.class);
    private final BCIProposalClient client = mock(BCIProposalClient.class);
    private final BciProposalAttemptRepository repo = mock(BciProposalAttemptRepository.class);
    private final BciProposalService service = new BciProposalService(auth, client, repo);
    private final Map<String, BciProposalAttempt> stored = new ConcurrentHashMap<>();
    private QuoterModel quote;
    private final BciProposalDetails details = new BciProposalDetails(13, 103, "Calle Prueba 123", null, null);
    private final BCIProposalResponse accepted = new BCIProposalResponse(true,
            Base64.getEncoder().encodeToString("%PDF-1.4\nlocal fixture".getBytes()), "https://apigwp.bciseguros.cl/payment");

    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "branch", "G");
        var token = new BCITokenCreatePojo();
        token.setInternalErrorCode(-1); token.setToken("fresh-local-token");
        when(auth.createToken()).thenReturn(token);
        when(client.submit(anyString(), any())).thenReturn(accepted);
        when(repo.existsById(anyString())).thenAnswer(i -> stored.containsKey(i.getArgument(0)));
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(stored.get(i.getArgument(0))));
        when(repo.insert(any(BciProposalAttempt.class))).thenAnswer(i -> {
            BciProposalAttempt a = i.getArgument(0);
            if (stored.putIfAbsent(a.quotationId(), a) != null) throw new DuplicateKeyException("reserved");
            return a;
        });
        when(repo.save(any(BciProposalAttempt.class))).thenAnswer(i -> {
            BciProposalAttempt a = i.getArgument(0); stored.put(a.quotationId(), a); return a;
        });
        quote = new QuoterHelper().createQuoteStructure(new QuoterOwnerModel("12345678-5", "Ana", "Perez", "Soto"),
                new QuoterCarModel("TEST12", "MARCA", "MODELO", "2024", "", "VERDE", "MOTOR", "CHASIS", ""),
                new QuoterPurchaserModel("12.345.678-5", "Ana", "Perez", "Soto", "ana@example.invalid", "+56912345678", "0"),
                "Recopilando", LocalDateTime.now());
        var p = quote.getQuoterPlanData();
        p.setInsurerAlias("aseguradora4"); p.setQuoterPlanId("22000653"); p.setStrNroCotizacionBCI("A".repeat(32));
        p.setTotalMonths(11); p.setDeductibleDesc("Deducible 3 UF");
        p.setGrossPriceUF(new BigDecimal("22.00")); p.setMonthlyPriceUF(new BigDecimal("2.00"));
        quote.setBciQuoteContext(context(OffsetDateTime.now().plusDays(29).toString(), "12345678-5"));
    }

    private BciQuoteContext context(String expiry, String owner) {
        return new BciQuoteContext("A".repeat(32), "12345678-5", owner, 2, LocalDateTime.now(), expiry,
                "TEST12", "MARCA", "MODELO", "2024", List.of(new BciQuoteContext.Option(22000653, 2,
                        "Deducible 3 UF", 11, new BigDecimal("22"), new BigDecimal("2"))));
    }

    @Test void cannotUseQa2OrLegacyTariffInQa1() {
        ReflectionTestUtils.setField(service, "baseUrl", "https://apigw.qa.bciseguros.cl/ApiCotizadores");
        assertThrows(IllegalArgumentException.class, () -> service.buildRequest(quote, details));
        var c = quote.getBciQuoteContext();
        quote.setBciQuoteContext(new BciQuoteContext(c.quotationId(), c.purchaserRut(), c.ownerRut(), c.paymentMethod(),
                c.obtainedAt(), c.expiresAt(), c.plate(), c.brand(), c.model(), c.year(), c.options(), 42,
                "https://apigwp.bciseguros.cl/ApiCotizadores"));
        assertThrows(IllegalArgumentException.class, () -> service.buildRequest(quote, details));
    }
    @Test void contractorContactsCanCompleteMissingBuyerContactWithoutChangingIdentity() {
        quote.getQuoterPurchaserData().setPhone("");
        var result = service.buildRequest(quote, new BciProposalDetails(13, 103, "Domicilio 123", null, null,
                "987654321", "payer@example.invalid"));
        var json = new ObjectMapper().valueToTree(result);
        assertEquals(987654321, json.at("/contratante/int_Celular").intValue());
        assertEquals(987654321, json.at("/asegurado/int_Celular").intValue());
    }

    @Test void requestUsesQuotedDeductibleIdNotUfAndNumericContacts() throws Exception {
        var request = service.buildRequest(quote, details);
        var json = new ObjectMapper().valueToTree(request);
        assertEquals(2, json.get("int_IdDeducibleSeleccionado").intValue());
        assertEquals(2, json.get("int_IdFormaPago").intValue());
        assertEquals(11, json.get("int_CantidadCuotas").intValue());
        assertTrue(json.at("/contratante/int_Celular").isInt());
        assertEquals(912345678, json.at("/contratante/int_Celular").intValue());
        assertEquals(12345678, json.at("/contratante/int_Rut").intValue());
        assertEquals("5", json.at("/contratante/str_Dv").textValue());
        assertEquals("G", json.get("sucursalAs400").textValue());
        assertEquals(9, json.size());
    }

    @Test void compositeWebKeysResolveOnlyTheExactTrustedProductAndDeductible() {
        for (String key : List.of("22000653_3", "BCI_22000653_3", "BCI_22000653", "22000653")) {
            quote.getQuoterPlanData().setQuoterPlanId(key);
            var json = new ObjectMapper().valueToTree(service.buildRequest(quote, details));
            assertEquals(22000653, json.get("int_codigo_Producto").intValue());
            assertEquals(2, json.get("int_IdDeducibleSeleccionado").intValue());
        }
        for (String key : List.of("22000653_20", "22000651_3", "22000653_03", "22000653_3_extra", "22000653_bad")) {
            quote.getQuoterPlanData().setQuoterPlanId(key);
            assertThrows(IllegalArgumentException.class, () -> service.buildRequest(quote, details));
        }
        quote.getQuoterPlanData().setQuoterPlanId("22000653_3");
        quote.getQuoterPlanData().setGrossPriceUF(BigDecimal.ONE);
        assertThrows(IllegalArgumentException.class, () -> service.buildRequest(quote, details));
        verifyNoInteractions(auth, client, repo);
    }

    @Test void twentyUfCompositeKeyUsesTheInsurersDeductibleId() {
        var c = quote.getBciQuoteContext();
        quote.setBciQuoteContext(new BciQuoteContext(c.quotationId(), c.purchaserRut(), c.ownerRut(), c.paymentMethod(),
                c.obtainedAt(), c.expiresAt(), c.plate(), c.brand(), c.model(), c.year(),
                List.of(new BciQuoteContext.Option(22000653, 6, "Deducible 20 UF", 11, new BigDecimal("22"), new BigDecimal("2")))));
        quote.getQuoterPlanData().setQuoterPlanId("22000653_20");
        quote.getQuoterPlanData().setDeductibleDesc("Deducible 20 UF");
        assertEquals(6, new ObjectMapper().valueToTree(service.buildRequest(quote, details)).get("int_IdDeducibleSeleccionado").intValue());
    }

    @Test void reservationPrecedesEmissionAndResultIsPersisted() {
        assertEquals(accepted, service.issue("user", quote, "transaction", details));
        var order = inOrder(auth, client, repo);
        order.verify(auth).createToken();
        order.verify(client).validateCommune("fresh-local-token", 13, 103);
        order.verify(repo).insert(any(BciProposalAttempt.class));
        order.verify(client).submit(eq("fresh-local-token"), any());
        order.verify(repo).save(argThat(a -> "FINALIZING".equals(a.state()) && accepted.equals(a.response())));
    }

    @Test void repeatDoesNotSendAgainEvenBeforeLocalTransactionExists() {
        service.issue("user", quote, "one", details);
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "two", details));
        verify(client, times(1)).submit(anyString(), any());
    }

    @Test void timeoutIsUnknownAndNeverAutomaticallyRetried() {
        when(client.submit(anyString(), any())).thenThrow(new ResourceAccessException("timeout"));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        assertEquals("UNKNOWN", stored.get("A".repeat(32)).state());
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "two", details));
        verify(client, times(1)).submit(anyString(), any());
    }

    @Test void rejectedResponseDoesNotReturnSuccessOrKeepPersonalDocuments() {
        when(client.submit(anyString(), any())).thenReturn(new BCIProposalResponse(false, "ignored", "ignored"));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        assertEquals("REJECTED", stored.get("A".repeat(32)).state());
        assertNull(stored.get("A".repeat(32)).response());
    }

    @Test void incompleteAcceptanceIsUnknown() {
        when(client.submit(anyString(), any())).thenReturn(new BCIProposalResponse(true, null, accepted.paymentUrl()));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        assertEquals("UNKNOWN", stored.get("A".repeat(32)).state());
    }

    @Test void disabledMakesNoExternalCalls() {
        ReflectionTestUtils.setField(service, "enabled", false);
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client, repo);
    }

    @Test void invalidTokenMakesNoCatalogOrEmissionCalls() {
        var failed = new BCITokenCreatePojo(); failed.setInternalErrorCode(40);
        when(auth.createToken()).thenReturn(failed);
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(client);
        verify(repo, never()).insert(any(BciProposalAttempt.class));
    }

    @Test void invalidCommuneIsRejectedBeforeReservation() {
        doThrow(new IllegalArgumentException("Comuna BCI invalida")).when(client).validateCommune(anyString(), anyInt(), anyInt());
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verify(client, never()).submit(anyString(), any());
        verify(repo, never()).insert(any(BciProposalAttempt.class));
    }

    @Test void historicalQuoteWithoutEvidenceRequiresRetariffing() {
        quote.setBciQuoteContext(null);
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void expiredQuoteIsNotSent() {
        quote.setBciQuoteContext(context(OffsetDateTime.now().minusMinutes(1).toString(), "12345678-5"));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void changedBuyerRutIsNotSent() {
        quote.getQuoterPurchaserData().setPersonalId("11111111-1");
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void changedVehicleIsNotSent() {
        quote.getQuoterCarData().setPpu("OTHER1");
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void changedPriceOrDeductibleOrProductIsNotSent() {
        quote.getQuoterPlanData().setGrossPriceUF(BigDecimal.ONE);
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        quote.getQuoterPlanData().setGrossPriceUF(new BigDecimal("22"));
        quote.getQuoterPlanData().setDeductibleDesc("Deducible 5 UF");
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        quote.getQuoterPlanData().setDeductibleDesc("Deducible 3 UF");
        quote.getQuoterPlanData().setQuoterPlanId("22000651");
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void differentInsuredRequiresTheirOwnContact() {
        quote.getQuoterOwnerData().setPersonalId("11111111-1");
        quote.getQuoterPurchaserData().setOwnerRelationOption("1");
        quote.setBciQuoteContext(context(OffsetDateTime.now().plusDays(2).toString(), "11111111-1"));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void oversizedNameIsNotSilentlyTruncated() {
        quote.getQuoterOwnerData().setName("A".repeat(21));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "one", details));
        verifyNoInteractions(auth, client);
    }

    @Test void persistenceFailureAfterRemoteAcceptanceCannotCauseReemission() {
        when(repo.save(any(BciProposalAttempt.class))).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class, () -> service.issue("user", quote, "one", details));
        assertThrows(BciProposalException.class, () -> service.issue("user", quote, "two", details));
        verify(client, times(1)).submit(anyString(), any());
    }

    @Test void concurrentRequestsSendOnlyOneProposal() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> attempt("one"));
            var second = pool.submit(() -> attempt("two"));
            assertEquals(1, first.get() + second.get());
        }
        verify(client, times(1)).submit(anyString(), any());
    }

    private int attempt(String id) {
        try { service.issue("user", quote, id, details); return 1; }
        catch (BciProposalException e) { return 0; }
    }

    @Test void savedProposalIsOnlyReturnedToItsOwner() {
        service.issue("user", quote, "one", details);
        assertEquals(accepted, service.existing("user", quote).get("bciProposal"));
        assertTrue(service.existing("other", quote).isEmpty());
    }
}
