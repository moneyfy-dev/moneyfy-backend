package com.referidos.app.segurosref.services.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.util.ReflectionTestUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.result.UpdateResult;
import com.sun.net.httpserver.HttpServer;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.integrations.bci.clients.*;
import com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext;
import com.referidos.app.segurosref.integrations.email.providers.EmailAppProvider;
import com.referidos.app.segurosref.integrations.fdi.clients.FDIQuotationClient;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.repositories.*;
import com.referidos.app.segurosref.requests.*;
import com.referidos.app.segurosref.services.*;
import com.referidos.app.segurosref.validators.QuoterValidator;

/** Real BCI HTTP clients + completion/generation services, isolated Mongo and mail. No external emission. */
class BciQa1ProposalIntegrationTest {
    private HttpServer server;
    private final UserRepository users = mock(UserRepository.class);
    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final BciProposalAttemptRepository attempts = mock(BciProposalAttemptRepository.class);
    private final EmailAppProvider mail = mock(EmailAppProvider.class);
    private final Map<String, BciProposalAttempt> stored = new ConcurrentHashMap<>();
    private final AtomicInteger emissions = new AtomicInteger();
    private final AtomicInteger tokens = new AtomicInteger();
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private UserModel user;
    private QuoterModel quote;
    private QuoterServiceImpl generation;
    private BciQuoteDetailsService completion;
    private String proposalBody;
    private String outcome = "accepted";
    private final String email = "broker@example.invalid";

    @BeforeEach void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ApiCotizadores/", exchange -> {
            assertEquals("POST", exchange.getRequestMethod());
            String path = exchange.getRequestURI().getPath();
            String body = "";int code=200;
            if (path.endsWith("/GenerarToken")) {tokens.incrementAndGet();body="local-fixture-token";}
            else {
                assertEquals("Bearer local-fixture-token", exchange.getRequestHeaders().getFirst("Authorization"));
                if (path.endsWith("/GetRegion")) body="{\"bool_Estado\":true,\"resultado\":{\"regiones\":[{\"int_Id\":13}]}}";
                else if (path.endsWith("/GetComuna")) {
                    assertEquals("IdRegion=13", exchange.getRequestURI().getQuery());
                    body="{\"bool_Estado\":true,\"resultado\":{\"comunas\":[{\"int_Id\":103}]}}";
                } else if (path.endsWith("/Tarificar")) {
                    body="{\"bool_Estado\":true,\"resultado\":{\"str_NroCotizacion\":\""+"A".repeat(32)+"\",\"dt_FinVigencia\":\""
                        +OffsetDateTime.now().plusDays(1)+"\",\"lst_Productos\":[{\"producto\":{\"int_Codigo_Producto\":22000653,\"int_CantidadCuotas\":11,\"nombreProducto\":\"Plan\"},"
                        +"\"lst_TarifaVehiculos\":[{\"estadoTarifa\":{\"codigo\":0},\"lst_Tarifa\":[{\"int_IdDeducible\":2,\"int_UfDeducible\":3,\"dec_ValorBrutoUfConInteres\":22,\"int_ValorCuotaUf\":2}]}]}]}}";
                } else if (path.endsWith("/Emitir/Propuesta")) {
                    emissions.incrementAndGet();proposalBody=new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    if (outcome.equals("accepted")) body=json.writeValueAsString(Map.of("bool_Estado",true,"resultado",Map.of("str_Propuesta",
                        Base64.getEncoder().encodeToString("%PDF-1.4\nlocal fixture".getBytes(StandardCharsets.UTF_8)),
                        "str_LinkPago","https://apigw.qa.bciseguros.cl/payment")));
                    else if (outcome.equals("rejected")) body="{\"bool_Estado\":false}";
                    else {code=503;body="{}";}
                } else {code=404;body="{}";}
            }
            var bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(code,bytes.length);try(var out=exchange.getResponseBody()){out.write(bytes);}
        });
        server.start();
        String base="http://127.0.0.1:"+server.getAddress().getPort()+"/ApiCotizadores";
        var auth=new BCIAuthClient();ReflectionTestUtils.setField(auth,"bciBaseUrl",base);
        ReflectionTestUtils.setField(auth,"bciUser","fixture");ReflectionTestUtils.setField(auth,"bciPassword","fixture-only");
        var tariff=new BCIQuotationClient(auth);ReflectionTestUtils.setField(tariff,"bciBaseUrl",base);
        var proposal=new BciProposalService(auth,new BCIProposalClient(base,1000,1000),attempts);
        ReflectionTestUtils.setField(proposal,"enabled",true);ReflectionTestUtils.setField(proposal,"branch","G");ReflectionTestUtils.setField(proposal,"baseUrl",base);
        when(attempts.existsById(anyString())).thenAnswer(i->stored.containsKey(i.getArgument(0)));
        when(attempts.findById(anyString())).thenAnswer(i->Optional.ofNullable(stored.get(i.getArgument(0))));
        when(attempts.insert(any(BciProposalAttempt.class))).thenAnswer(i->{BciProposalAttempt a=i.getArgument(0);stored.put(a.quotationId(),a);return a;});
        when(attempts.save(any(BciProposalAttempt.class))).thenAnswer(i->{BciProposalAttempt a=i.getArgument(0);stored.put(a.quotationId(),a);return a;});
        quote=new QuoterHelper().createQuoteStructure(new QuoterOwnerModel("12345678-5","Ana","Perez","Soto"),
            new QuoterCarModel("TEST12","MARCA","MODELO","2024","","VERDE","MOTOR","CHASIS",""),
            new QuoterPurchaserModel("12345678-5","Ana","Perez","Soto","ana@example.invalid","912345678","0"),"Iniciando",LocalDateTime.now());
        user=new UserModel("",null,null,new WalletModel(0,0,0,0),null);user.setUserId(new ObjectId());user.addQuoter(quote);
        when(users.findByPersonalData_Email(email)).thenReturn(Optional.of(user));
        var mongo=mock(MongoTemplate.class);
        when(mongo.updateFirst(any(Query.class),any(Update.class),eq(UserModel.class))).thenAnswer(i->{
            var update=(Update)i.getArgument(1);var fields=update.getUpdateObject().get("$set",Document.class);
            quote.setBciCompletionData((BciCompletionData)fields.get("quoters.$.bciCompletionData"));return UpdateResult.acknowledged(1,1L,null);
        });
        completion=new BciQuoteDetailsService(users,mongo,proposal);
        assertEquals(200,completion.complete(new CompleteBciQuoteRequest(quote.getQuoterId(),new BciTariffDetails(null,42),
            new BciProposalDetails(13,103,"Domicilio 123",null,null)),email).getStatusCode().value());
        var context=(BciQuoteContext)tariff.quoteVehicle(4,107,2024,"12345678-5",quote.getBciCompletionData().ownerRut(),quote.getBciCompletionData().ownerAge())[3];
        quote.setBciQuoteContext(new BciQuoteContext(context.quotationId(),context.purchaserRut(),context.ownerRut(),context.paymentMethod(),context.obtainedAt(),
            context.expiresAt(),"TEST12","MARCA","MODELO","2024",context.options(),context.ownerAge(),context.sourceBaseUrl()));
        var plan=quote.getQuoterPlanData();plan.setInsurerAlias("aseguradora4");plan.setQuoterPlanId("22000653");plan.setStrNroCotizacionBCI(context.quotationId());
        plan.setTotalMonths(11);plan.setDeductibleDesc("Deducible 3 UF");plan.setGrossPriceUF(new BigDecimal("22"));plan.setMonthlyPriceUF(new BigDecimal("2"));
        quote.setQuoterStatus("Recopilando");
        generation=new QuoterServiceImpl(users,mock(InsurerRepository.class),mock(BrandRepository.class),mock(PlanRepository.class),transactions,
            mock(ReferredRepository.class),mock(QuoterValidator.class),tariff,mock(BCIVehicleClient.class),proposal,mock(FDIQuotationClient.class),mail,new QuoterHelper());
        ReflectionTestUtils.setField(generation,"commissionUserC",35000);
        when(transactions.save(any(TransactionModel.class))).thenAnswer(i->{
            when(transactions.existsByUserIdAndQuoterId(user.getUserId(),quote.getQuoterId())).thenReturn(true);return i.getArgument(0);
        });
    }
    @AfterEach void close() { server.stop(0); }

    @Test void savedDetailsTariffEmissionPendingTransactionAndCachedResponse() throws Exception {
        var ready=json.valueToTree(completion.get(quote.getQuoterId(),email).getBody());
        assertTrue(ready.at("/data/readyToSubmit").booleanValue(), ready.toString());
        var response=generation.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),email);
        assertEquals(200,response.getStatusCode().value());
        var body=json.valueToTree(response.getBody());assertTrue(body.at("/data/data/bciProposal/bool_Estado").booleanValue());
        assertEquals("Pendiente",quote.getQuoterStatus());assertEquals(35000,user.getWallet().getOutstandingBalance());
        var wire=json.readTree(proposalBody);assertEquals("G",wire.get("sucursalAs400").textValue());
        assertEquals("Domicilio 123",wire.at("/contratante/str_Direccion").textValue());assertEquals(2,wire.get("int_IdDeducibleSeleccionado").intValue());
        assertEquals(200,generation.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),email).getStatusCode().value());
        assertEquals(1,emissions.get());assertEquals(2,tokens.get());verify(mail,times(1)).sendBciQuoteDetails(eq(user),eq(quote),argThat(p -> Boolean.TRUE.equals(p.accepted())
            && p.proposalPdf().equals(body.at("/data/data/bciProposal/str_Propuesta").textValue())
            && p.paymentUrl().equals(body.at("/data/data/bciProposal/str_LinkPago").textValue())));
        verify(mail,never()).sendQuoteDetails(any(),any());
        verify(transactions,times(1)).save(argThat(t -> "Pendiente".equals(t.getStatus())
            && !t.getCommissions().isEmpty()
            && t.getCommissions().stream().allMatch(c -> "Pendiente".equals(c.getCommissionStatus()))));
        assertEquals(0,user.getWallet().getAvailableBalance());
    }
    @Test void rejectedProposalNeverCreatesPendingCommissionAndCannotResubmit() {
        outcome="rejected";
        assertEquals(424,generation.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),email).getStatusCode().value());
        assertEquals("REJECTED",stored.values().iterator().next().state());assertEquals(0,user.getWallet().getOutstandingBalance());
        assertEquals(424,generation.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),email).getStatusCode().value());
        assertEquals(1,emissions.get());verify(transactions,never()).save(any());verifyNoInteractions(mail);
    }
    @Test void uncertainHttpFailureNeverCreatesCommissionOrReissues() {
        outcome="unknown";
        assertEquals(424,generation.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),email).getStatusCode().value());
        assertEquals("UNKNOWN",stored.values().iterator().next().state());
        assertEquals(424,generation.generateTransaction(new GenerateTransactionRequest(quote.getQuoterId()),email).getStatusCode().value());
        assertEquals(1,emissions.get());assertEquals(0,user.getWallet().getOutstandingBalance());verify(transactions,never()).save(any());verifyNoInteractions(mail);
    }
}
