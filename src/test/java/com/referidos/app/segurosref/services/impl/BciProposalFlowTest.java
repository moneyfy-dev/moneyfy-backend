package com.referidos.app.segurosref.services.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.integrations.bci.clients.BCIQuotationClient;
import com.referidos.app.segurosref.integrations.bci.clients.BCIVehicleClient;
import com.referidos.app.segurosref.services.BciProposalService;
import com.referidos.app.segurosref.integrations.bci.BciProposalException;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;
import com.referidos.app.segurosref.integrations.email.providers.EmailAppProvider;
import com.referidos.app.segurosref.integrations.fdi.clients.FDIQuotationClient;
import com.referidos.app.segurosref.models.QuoterModel;
import com.referidos.app.segurosref.models.UserModel;
import com.referidos.app.segurosref.models.WalletModel;
import com.referidos.app.segurosref.repositories.*;
import com.referidos.app.segurosref.requests.GenerateTransactionRequest;
import com.referidos.app.segurosref.validators.QuoterValidator;

class BciProposalFlowTest {
    private final UserRepository users = mock(UserRepository.class);
    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final ReferredRepository referrals = mock(ReferredRepository.class);
    private final EmailAppProvider email = mock(EmailAppProvider.class);
    private final BciProposalService bci = mock(BciProposalService.class);
    private final QuoterServiceImpl service = new QuoterServiceImpl(users, mock(InsurerRepository.class),
            mock(BrandRepository.class), mock(PlanRepository.class), transactions, referrals,
            mock(QuoterValidator.class), mock(BCIQuotationClient.class), mock(BCIVehicleClient.class),
            bci, mock(FDIQuotationClient.class), email, new QuoterHelper());

    private UserModel userWithQuote(String insurerAlias) {
        ReflectionTestUtils.setField(service, "commissionUserC", 35000);
        ReflectionTestUtils.setField(service, "commissionUserB", 10000);
        ReflectionTestUtils.setField(service, "commissionUserA", 5000);
        UserModel user = new UserModel("", null, null, new WalletModel(0, 0, 0, 0), null);
        user.setUserId(new ObjectId());
        QuoterModel quote = new QuoterHelper().createQuoteStructure(null, null, null,
                "Recopilando", LocalDateTime.now());
        quote.getQuoterPlanData().setInsurerAlias(insurerAlias);
        user.addQuoter(quote);
        when(users.findByPersonalData_Email("user@example.invalid")).thenReturn(Optional.of(user));
        return user;
    }

    @Test void bciRejectedDoesNotWriteMongoOrSendEmail() {
        UserModel user = userWithQuote("aseguradora4");
        QuoterModel quote = user.getQuoters().get(0);
        when(bci.issue(eq(user.getUserId()), eq(quote), any(), any())).thenThrow(new BciProposalException("BCI rechazo la propuesta"));

        var result = service.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),
                "user@example.invalid");

        assertEquals(424, result.getStatusCode().value());
        assertEquals("Recopilando", quote.getQuoterStatus());
        assertEquals(0, user.getWallet().getOutstandingBalance());
        verify(users, never()).saveAll(any());
        verify(transactions, never()).save(any());
        verifyNoInteractions(email, referrals);
    }

    @Test void bciOkPrecedesMongoWrites() {
        UserModel user = userWithQuote("aseguradora4");
        QuoterModel quote = user.getQuoters().get(0);
        when(bci.issue(eq(user.getUserId()), eq(quote), any(), any())).thenReturn(new BCIProposalResponse(true, "pdf", "https://apigwp.bciseguros.cl/payment"));

        var result = service.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),
                "user@example.invalid");

        assertEquals(200, result.getStatusCode().value());
        assertEquals("Pendiente", quote.getQuoterStatus());
        assertEquals(35000, user.getWallet().getOutstandingBalance());
        var response = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(result.getBody());
        assertEquals(true, response.at("/data/data/bciProposal/bool_Estado").booleanValue());
        assertEquals("https://apigwp.bciseguros.cl/payment", response.at("/data/data/bciProposal/str_LinkPago").textValue());
        InOrder order = inOrder(bci, users, transactions);
        order.verify(bci).issue(eq(user.getUserId()), eq(quote), any(), any());
        order.verify(users).saveAll(any());
        order.verify(transactions).save(any());
        verify(email).sendBciQuoteDetails(eq(user), eq(quote), any(BCIProposalResponse.class));
        verify(email, never()).sendQuoteDetails(any(), any());
    }

    @Test void generationUsesPreviouslyCompletedDetails() {
        var user = userWithQuote("aseguradora4");var quote = user.getQuoters().get(0);
        var details = new com.referidos.app.segurosref.requests.BciProposalDetails(13, 103, "Domicilio 123", null, null);
        quote.setBciCompletionData(new com.referidos.app.segurosref.models.BciCompletionData("12345678-5", 42, details));
        service.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()), "user@example.invalid");
        verify(bci).issue(eq(user.getUserId()), eq(quote), any(), eq(details));
    }

    @Test void partialGenerationRequestKeepsSavedProposalFields() {
        var user = userWithQuote("aseguradora4");var quote = user.getQuoters().get(0);
        var saved = new com.referidos.app.segurosref.requests.BciProposalDetails(13, 103, "Domicilio 123", null, null);
        quote.setBciCompletionData(new com.referidos.app.segurosref.models.BciCompletionData("12345678-5", 42, saved));
        var patch = new com.referidos.app.segurosref.requests.BciProposalDetails(null, null, null, "987654321", null);
        service.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId(), patch), "user@example.invalid");
        verify(bci).issue(eq(user.getUserId()), eq(quote), any(), eq(saved.overlay(patch)));
    }
    @Test void fdiFlowDoesNotCallBci() {
        UserModel user = userWithQuote("aseguradora5");
        QuoterModel quote = user.getQuoters().get(0);

        var result = service.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),
                "user@example.invalid");

        assertEquals(200, result.getStatusCode().value());
        verifyNoInteractions(bci);
        verify(transactions).save(any());
        verify(email).sendQuoteDetails(user, quote);
        verify(email, never()).sendBciQuoteDetails(any(), any(), any());
        assertEquals("Pendiente", quote.getQuoterStatus());
    }

    @Test void duplicateTransactionDoesNotCallBciAgain() {
        UserModel user = userWithQuote("aseguradora4");
        QuoterModel quote = user.getQuoters().get(0);
        when(transactions.existsByUserIdAndQuoterId(user.getUserId(), quote.getQuoterId())).thenReturn(true);

        var result = service.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),
                "user@example.invalid");

        assertEquals(200, result.getStatusCode().value());
        verify(bci, never()).issue(any(), any(), any(), any());
        verify(transactions, never()).save(any());
    }
}
