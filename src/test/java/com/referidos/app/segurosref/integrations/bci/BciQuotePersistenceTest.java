package com.referidos.app.segurosref.integrations.bci;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;
import com.referidos.app.segurosref.models.QuoterModel;
import com.referidos.app.segurosref.models.BciProposalAttempt;

class BciQuotePersistenceTest {
    @Test void tariffEvidenceIsStoredAndRoundTripsButIsNotExposedInJson() throws Exception {
        var conversions = MongoCustomConversions.create(adapter -> {});
        var mapping = new MongoMappingContext();
        mapping.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        mapping.setInitialEntitySet(Set.of(QuoterModel.class, BciProposalAttempt.class));
        mapping.afterPropertiesSet();
        var converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, mapping);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        var quote = new QuoterHelper().createQuoteStructure(null, null, null, "Recopilando", LocalDateTime.now());
        var context = new BciQuoteContext("A".repeat(32), "12345678-5", "12345678-5", 2,
                LocalDateTime.of(2026, 12, 28, 10, 0), OffsetDateTime.now().plusDays(1).toString(),
                "TEST12", "MARCA", "MODELO", "2024", List.of(new BciQuoteContext.Option(22000653, 2,
                        "Deducible 3 UF", 11, BigDecimal.TEN, BigDecimal.ONE)));
        quote.setBciQuoteContext(context);
        quote.setBciCompletionData(new com.referidos.app.segurosref.models.BciCompletionData("12345678-5", 42,
                new com.referidos.app.segurosref.requests.BciProposalDetails(13, 103, "Domicilio 123", null, null)));
        var document = new Document(); converter.write(quote, document);
        assertNotNull(document.get("bciCompletionData"));
        assertEquals(quote.getBciCompletionData(), converter.read(QuoterModel.class, document).getBciCompletionData());
        assertFalse(new ObjectMapper().findAndRegisterModules().valueToTree(quote).has("bciCompletionData"));
        assertNotNull(document.get("bciQuoteContext"));
        assertEquals(context, converter.read(QuoterModel.class, document).getBciQuoteContext());
        assertFalse(new ObjectMapper().findAndRegisterModules().valueToTree(quote).has("bciQuoteContext"));
        var attempt = new BciProposalAttempt("A".repeat(32), "user", quote.getQuoterId(), "tx", "FINALIZING",
                LocalDateTime.of(2026, 12, 28, 10, 0), new BCIProposalResponse(true, "local-pdf", "local-link"));
        var saved = new Document(); converter.write(attempt, saved);
        assertEquals("A".repeat(32), saved.get("_id"));
        assertEquals(attempt, converter.read(BciProposalAttempt.class, saved));
    }
}
