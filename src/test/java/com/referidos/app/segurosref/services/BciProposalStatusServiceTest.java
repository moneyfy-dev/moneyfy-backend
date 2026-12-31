package com.referidos.app.segurosref.services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.integrations.bci.dtos.*;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.repositories.*;
import com.referidos.app.segurosref.responses.GeneralResponse;

class BciProposalStatusServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final BciProposalAttemptRepository attempts = mock(BciProposalAttemptRepository.class);
    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final BciProposalStatusService service = new BciProposalStatusService(users, attempts, transactions);
    private UserModel user;
    private QuoterModel quote;
    private final String email = "owner@example.invalid";
    private final String external = "A".repeat(32);
    private final BCIProposalResponse proposal = new BCIProposalResponse(true,
            Base64.getEncoder().encodeToString("%PDF-1.4 fixture".getBytes()), "https://apigw.qa.bciseguros.cl/payment/fixture");

    @BeforeEach void setup() {
        user = new UserModel(null, null, null, null, null);user.setUserId(new ObjectId());
        quote = new QuoterHelper().createQuoteStructure(null, null, null, "Recopilando", LocalDateTime.now());
        quote.getQuoterPlanData().setInsurerAlias("aseguradora4");
        quote.setBciQuoteContext(new BciQuoteContext(external, "12345678-5", "12345678-5", 2,
                LocalDateTime.now(), OffsetDateTime.now().plusDays(1).toString(), "TEST12", "BRAND", "MODEL", "2024", List.of()));
        user.addQuoter(quote);when(users.findByPersonalData_Email(email)).thenReturn(Optional.of(user));
    }
    private void attempt(String state, BCIProposalResponse response) {
        when(attempts.findById(external)).thenReturn(Optional.of(new BciProposalAttempt(external,
                user.getUserId(), quote.getQuoterId(), "transaction", state, LocalDateTime.now(), response)));
    }
    private Map<?, ?> result() {
        var response = service.get(quote.getQuoterId(), email);
        assertEquals(200, response.getStatusCode().value());
        return (Map<?, ?>) ((GeneralResponse) response.getBody()).data();
    }
    @Test void readsPersistedCompleteResultWithoutWritingOrCallingInsurer() {
        attempt("FINALIZING", proposal);
        var tx = mock(TransactionModel.class);when(tx.getTransactionId()).thenReturn("transaction");
        when(transactions.findByUserIdAndQuoterId(user.getUserId(), quote.getQuoterId())).thenReturn(Optional.of(tx));
        var data = result();assertEquals("READY", data.get("state"));assertSame(proposal, data.get("bciProposal"));
        verify(attempts).findById(external);verifyNoMoreInteractions(attempts);
        verify(transactions).findByUserIdAndQuoterId(user.getUserId(), quote.getQuoterId());verifyNoMoreInteractions(transactions);
    }
    @Test void acceptedRemoteResultWaitsForLocalTransactionBeforeShowingSuccess() {
        attempt("FINALIZING", proposal);assertEquals("PROCESSING", result().get("state"));
        assertFalse(result().containsKey("bciProposal"));
    }
    @Test void submittingDoesNotExposePartialResult() {
        attempt("SUBMITTING", null);assertEquals("PROCESSING", result().get("state"));
    }
    @Test void unknownAndRejectedRemainBlockedEvenWithAnAttachedResponse() {
        for (var state : List.of("UNKNOWN", "REJECTED")) {
            attempt(state, proposal);var data = result();assertEquals("REVIEW_REQUIRED", data.get("state"));
            assertFalse(data.containsKey("bciProposal"));
        }
    }
    @Test void mismatchedTransactionCannotExposeDocument() {
        attempt("FINALIZING", proposal);var tx=mock(TransactionModel.class);when(tx.getTransactionId()).thenReturn("other");
        when(transactions.findByUserIdAndQuoterId(user.getUserId(),quote.getQuoterId())).thenReturn(Optional.of(tx));
        assertFalse(result().containsKey("bciProposal"));
    }
    @Test void quoteOwnershipIsCheckedBeforeReadingAttemptOrTransaction() {
        assertEquals(404,service.get(new ObjectId().toString(),email).getStatusCode().value());
        assertEquals(404,service.get("invalid",email).getStatusCode().value());
        verifyNoInteractions(attempts,transactions);
    }
    @Test void attemptOwnershipIsCheckedIndependentlyOfQuoteOwnership() {
        when(attempts.findById(external)).thenReturn(Optional.of(new BciProposalAttempt(external,
                "another-user",quote.getQuoterId(),"transaction","FINALIZING",LocalDateTime.now(),proposal)));
        assertEquals("REVIEW_REQUIRED",result().get("state"));verifyNoInteractions(transactions);
    }
    @Test void absentAttemptIsNotASuccessAndDoesNotTriggerSubmission() {
        assertEquals("NOT_SUBMITTED",result().get("state"));verifyNoInteractions(transactions);
    }
}
