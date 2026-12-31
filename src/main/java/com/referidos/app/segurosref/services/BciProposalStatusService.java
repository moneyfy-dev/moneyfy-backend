package com.referidos.app.segurosref.services;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import com.referidos.app.segurosref.helpers.ResponseHelper;
import com.referidos.app.segurosref.integrations.bci.clients.BCIProposalClient;
import com.referidos.app.segurosref.repositories.BciProposalAttemptRepository;
import com.referidos.app.segurosref.repositories.TransactionRepository;
import com.referidos.app.segurosref.repositories.UserRepository;

/** Read persisted results after a lost HTTP response. Never calls an insurer or writes data. */
@Service
@RequiredArgsConstructor
public class BciProposalStatusService {
    private final UserRepository users;
    private final BciProposalAttemptRepository attempts;
    private final TransactionRepository transactions;

    public ResponseEntity<?> get(String quoterId, String email) {
        if (quoterId == null || !ObjectId.isValid(quoterId)) return ResponseHelper.notFound("Cotizacion no encontrada");
        var user = users.findByPersonalData_Email(email).orElse(null);
        if (user == null) return ResponseHelper.notFound("Cotizacion no encontrada");
        var quote = user.getQuoters().stream().filter(q -> quoterId.equals(q.getQuoterId())).findFirst().orElse(null);
        if (quote == null) return ResponseHelper.notFound("Cotizacion no encontrada");
        if (quote.getQuoterPlanData() == null || !"aseguradora4".equals(quote.getQuoterPlanData().getInsurerAlias())) {
            return ResponseHelper.preconditionMap("La cotizacion no corresponde a BCI", Map.of());
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quoterId", quoterId);
        data.put("quoteStatus", quote.getQuoterStatus());
        data.put("state", "NOT_SUBMITTED");
        var context = quote.getBciQuoteContext();
        if (context == null) return ResponseHelper.ok("estado de propuesta BCI", data);
        var attempt = attempts.findById(context.quotationId()).orElse(null);
        if (attempt == null) return ResponseHelper.ok("estado de propuesta BCI", data);
        data.put("state", "REVIEW_REQUIRED");
        // The external quote number alone never grants access to another user's document.
        if (!user.getUserId().equals(attempt.userId()) || !quoterId.equals(attempt.quoterId())) {
            return ResponseHelper.ok("estado de propuesta BCI", data);
        }
        if ("SUBMITTING".equals(attempt.state()) || "FINALIZING".equals(attempt.state())) {
            data.put("state", "PROCESSING");
        }
        var tx = transactions.findByUserIdAndQuoterId(user.getUserId(), quoterId).orElse(null);
        if ("FINALIZING".equals(attempt.state()) && tx != null
                && attempt.transactionId().equals(tx.getTransactionId())
                && BCIProposalClient.isComplete(attempt.response())) {
            data.put("state", "READY");
            data.put("transactionId", tx.getTransactionId());
            data.put("bciProposal", attempt.response());
        }
        return ResponseHelper.ok("estado de propuesta BCI", data);
    }
}
