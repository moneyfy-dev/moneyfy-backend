package com.referidos.app.segurosref.services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.time.LocalDateTime;
import java.util.*;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import com.mongodb.client.result.UpdateResult;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.repositories.UserRepository;
import com.referidos.app.segurosref.requests.*;
import com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext;

class BciQuoteDetailsServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final BciProposalService proposals = mock(BciProposalService.class);
    private final BciQuoteDetailsService service = new BciQuoteDetailsService(users, mongo, proposals);
    private QuoterModel quote;
    private final String email = "broker@example.invalid";
    @BeforeEach void setup() {
        quote = new QuoterHelper().createQuoteStructure(new QuoterOwnerModel("12345678-5", "Ana", "Perez", "Soto"),
                null, new QuoterPurchaserModel("12345678-5", "Ana", "Perez", "Soto", "ana@example.invalid", "912345678", "0"),
                "Iniciando", LocalDateTime.now());
        var user = new UserModel(null, null, null, null, null); user.addQuoter(quote); user.setUserId(new ObjectId());
        when(users.findByPersonalData_Email(email)).thenReturn(Optional.of(user));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(UserModel.class))).thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }
    private CompleteBciQuoteRequest request(Integer age, BciProposalDetails details) {
        return new CompleteBciQuoteRequest(quote.getQuoterId(), age == null ? null : new BciTariffDetails(null, age), details);
    }
    @Test void sameOwnerReusesBuyerContactsButNeverBrokerBirthDate() {
        var data = service.merge(quote, null);
        var state = service.status(quote, data);
        var missing = (List<?>) state.get("missingRequiredFields");
        assertTrue(missing.contains("bciTariff.ownerAge"));
        assertFalse(missing.contains("bciTariff.ownerRut"));
        assertFalse(missing.contains("bciProposal.insuredPhone"));
        assertFalse(missing.contains("bciProposal.insuredEmail"));
        assertEquals(false, state.get("readyToSubmit"));
    }
    @Test void thirdPartyRequiresItsOwnContacts() {
        quote.getQuoterPurchaserData().setPersonalId("11111111-1");
        quote.getQuoterPurchaserData().setOwnerRelationOption("1");
        var state = service.status(quote, service.merge(quote, null));
        var missing = (List<?>) state.get("missingRequiredFields");
        assertTrue(missing.contains("bciProposal.insuredPhone"));
        assertTrue(missing.contains("bciProposal.insuredEmail"));
    }
    @Test void partialUpdatesPreserveSavedFields() {
        quote.setBciCompletionData(new BciCompletionData("12345678-5", 42,
                new BciProposalDetails(13, 103, "Domicilio 123", null, null)));
        var merged = service.merge(quote, request(null, new BciProposalDetails(null, null, null, "987654321", null)));
        assertEquals(42, merged.ownerAge()); assertEquals(13, merged.proposal().regionId());
        assertEquals("Domicilio 123", merged.proposal().contractorAddress());
        assertEquals("987654321", merged.proposal().insuredPhone());
    }
    @Test void suppliedInvalidDataDoesNotWrite() {
        assertEquals(428, service.complete(request(0, null), email).getStatusCode().value());
        assertEquals(428, service.complete(request(42, new BciProposalDetails(0, null, null, null, null)), email).getStatusCode().value());
        assertEquals(428, service.complete(request(42, new BciProposalDetails(null, null, "", null, null)), email).getStatusCode().value());
        assertEquals(428, service.complete(request(42, new BciProposalDetails(null, null, null, "123", null)), email).getStatusCode().value());
        assertEquals(428, service.complete(request(42, new BciProposalDetails(null, null, null, null, "bad")), email).getStatusCode().value());
        verifyNoInteractions(mongo);
    }
    @Test void identityMismatchRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.merge(quote,
                new CompleteBciQuoteRequest(quote.getQuoterId(), new BciTariffDetails("11111111-1", 42), null)));
    }
    @Test void cannotChangeAgeAlreadyUsedToTariff() {
        quote.setBciQuoteContext(new BciQuoteContext("quote", "12345678-5", "12345678-5", 2,
                LocalDateTime.now(), null, null, null, null, null, List.of(), 42, "QA1"));
        assertEquals(428, service.complete(request(43, null), email).getStatusCode().value());
        verifyNoInteractions(mongo);
    }
    @Test void unknownAndForeignQuoteReturn404() {
        assertEquals(404, service.complete(new CompleteBciQuoteRequest(new ObjectId().toString(), null, null), email).getStatusCode().value());
        assertEquals(404, service.get(quote.getQuoterId(), "other@example.invalid").getStatusCode().value());
        verifyNoInteractions(mongo);
    }
    @Test void fdiQuoteIsRejected() {
        quote.getQuoterPlanData().setInsurerAlias("aseguradora5");
        assertEquals(428, service.complete(request(42, null), email).getStatusCode().value());
        verifyNoInteractions(mongo);
    }
    @Test void reservedAndFinalQuotesCannotBeEdited() {
        when(proposals.isReserved(quote)).thenReturn(true);
        assertEquals(423, service.complete(request(42, null), email).getStatusCode().value());
        when(proposals.isReserved(quote)).thenReturn(false);quote.setQuoterStatus("Pendiente");
        assertEquals(423, service.complete(request(42, null), email).getStatusCode().value());
        verifyNoInteractions(mongo);
    }
    @Test void updateIsOwnedOptimisticAndNeverWritesWholeUserOrWallet() {
        assertEquals(200, service.complete(request(42, null), email).getStatusCode().value());
        var query = ArgumentCaptor.forClass(Query.class); var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq(UserModel.class));
        var criteria = query.getValue().getQueryObject().toString();
        assertTrue(criteria.contains(email));assertTrue(criteria.contains("$elemMatch"));
        assertTrue(criteria.contains("updatedDate"));assertTrue(criteria.contains("quoterStatus"));
        var writes = update.getValue().getUpdateObject().get("$set", org.bson.Document.class);
        assertEquals(Set.of("quoters.$.bciCompletionData", "quoters.$.updatedDate"), writes.keySet());
        verify(users, never()).save(any());
    }
    @Test void concurrentChangeReturns409() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(UserModel.class))).thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertEquals(409, service.complete(request(42, null), email).getStatusCode().value());
    }
    @Test void readinessRequiresBothCompleteDataAndEnabledEmission() {
        quote.setQuoterStatus("Recopilando");
        quote.setBciQuoteContext(new BciQuoteContext("quote", "12345678-5", "12345678-5", 2,
                LocalDateTime.now(), null, null, null, null, null, List.of(), 42, "QA1"));
        var data = service.merge(quote, request(42, new BciProposalDetails(13, 103, "Domicilio 123", null, null)));
        assertEquals(false, service.status(quote, data).get("readyToSubmit"));
        assertTrue(((List<?>)service.status(quote, data).get("pendingSteps")).contains("BCI_PROPOSAL_DISABLED"));
        when(proposals.isEnabled()).thenReturn(true);when(proposals.environment()).thenReturn("QA1");
        assertEquals(true, service.status(quote, data).get("readyToSubmit"));
        assertEquals("QA1", service.status(quote, data).get("bciEnvironment"));
    }
    @Test void completeDataBeforeTariffStillRequiresTariffAndSelection() {
        var data = service.merge(quote, request(42, new BciProposalDetails(13, 103, "Domicilio 123", null, null)));
        var state = service.status(quote, data);
        assertEquals(true, state.get("dataComplete"));assertEquals(false, state.get("readyToSubmit"));
        assertTrue(((List<?>)state.get("pendingSteps")).contains("SEARCH_BCI_PLAN_REQUIRED"));
    }
}
