package com.referidos.app.segurosref.integrations.email.providers;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.io.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;
import com.referidos.app.segurosref.integrations.email.clients.EmailDefaultClient;
import com.referidos.app.segurosref.models.*;
import jakarta.mail.*;
import jakarta.mail.internet.MimeMessage;

class EmailAppProviderTest {
    private final EmailDefaultClient client = mock(EmailDefaultClient.class);
    private final List<MimeMessage> sent = new ArrayList<>();
    private final byte[] officialPdf = "%PDF-1.7\nofficial fixture bytes\n%%EOF".getBytes(StandardCharsets.UTF_8);
    private final String paymentUrl = "https://apigw.qa.bciseguros.cl:8443/Apiventaasistida/Intencion/GenerarIntencionWsEmision?IndentificadorCot=fixture&Prefijo=CD2";
    private TemplateEngine engine;
    private EmailAppProvider provider;
    private UserModel user;
    private QuoterModel quote;
    private BCIProposalResponse proposal;

    @BeforeEach void setup() throws Exception {
        when(client.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        doAnswer(i -> {
            MimeMessage message=i.getArgument(0);message.saveChanges();var bytes=new ByteArrayOutputStream();message.writeTo(bytes);
            sent.add(new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(bytes.toByteArray())));return null;
        }).when(client).send(any(MimeMessage.class));
        var resolver=new ClassLoaderTemplateResolver();resolver.setPrefix("templates/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");resolver.setCharacterEncoding("UTF-8");
        engine=new org.thymeleaf.spring6.SpringTemplateEngine();engine.setTemplateResolver(resolver);provider=new EmailAppProvider(client,engine);configure();
        user=new UserModel("",null,new UserDataModel("Broker","Fixture","broker@example.invalid","912345678","",LocalDate.of(1980,1,1),"Activado",null),new WalletModel(0,0,0,0),null);
        quote=new QuoterHelper().createQuoteStructure(new QuoterOwnerModel("12345678-5","Ana","Perez","Soto"),
            new QuoterCarModel("TEST12","FIAT","MODELO","2020","","GRIS","MOTOR","CHASIS",""),
            new QuoterPurchaserModel("12345678-5","Ana","Perez","Soto","buyer@example.invalid","912345678","0"),"Pendiente",LocalDateTime.now());
        quote.getQuoterPlanData().setInsurerAlias("aseguradora4");
        proposal=new BCIProposalResponse(true,Base64.getEncoder().encodeToString(officialPdf),paymentUrl);
    }
    private void configure() {
        for (var e:Map.of("sender","sender@example.invalid","senderAlias","MoneyFy","subjectVehicleDetailsUser","Seguimiento ","subjectQuoterDetailsPurchaser","Propuesta ","templateVehicleDetailsUser","emails/vehicle-details-user","templateQuoterDetailsPurchaser","emails/quoter-details-purchaser").entrySet()) ReflectionTestUtils.setField(provider,e.getKey(),e.getValue());
    }
    private List<Part> parts(Part part) throws Exception {
        var result=new ArrayList<Part>();result.add(part);
        if(part.getContent() instanceof Multipart multi)for(int i=0;i<multi.getCount();i++)result.addAll(parts(multi.getBodyPart(i)));
        return result;
    }
    private MimeMessage buyer() throws Exception {
        for(var m:sent)if(m.getAllRecipients()[0].toString().equals("buyer@example.invalid"))return m;
        throw new AssertionError("buyer email absent");
    }
    private String content(MimeMessage m,String mime) throws Exception {
        for(var p:parts(m))if(p.isMimeType(mime))return (String)p.getContent();
        throw new AssertionError("content absent: "+mime);
    }
    private void assertOfficialAttachment(MimeMessage m) throws Exception {
        var attachments=new ArrayList<Part>();for(var p:parts(m))if(Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition()))attachments.add(p);
        assertEquals(1,attachments.size());assertEquals("propuesta-oficial-bci.pdf",attachments.get(0).getFileName());
        assertTrue(attachments.get(0).isMimeType("application/pdf"));assertArrayEquals(officialPdf,attachments.get(0).getInputStream().readAllBytes());
    }
    @Test void bciBuyerReceivesExactPdfAndOfficialUrlInRealHtmlMime() throws Exception {
        provider.sendBciQuoteDetails(user,quote,proposal);assertEquals(2,sent.size());
        assertOfficialAttachment(buyer());String html=content(buyer(),"text/html");
        assertTrue(html.contains(paymentUrl.replace("&","&amp;")));assertTrue(html.contains("Continuar al pago en BCI"));assertTrue(html.contains("Pendiente"));
        assertFalse(content(sent.get(0),"text/html").contains("Continuar al pago en BCI"));
        assertTrue(parts(sent.get(0)).stream().noneMatch(p->{try{return Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition());}catch(Exception e){throw new RuntimeException(e);}}));
        assertEquals("Pendiente",quote.getQuoterStatus());
    }
    @Test void templateFailureKeepsOfficialAttachmentAndUrlInPlainText() throws Exception {
        var broken=mock(TemplateEngine.class);when(broken.process(anyString(),any(org.thymeleaf.context.Context.class))).thenThrow(new IllegalStateException("template unavailable"));
        provider=new EmailAppProvider(client,broken);configure();provider.sendBciQuoteDetails(user,quote,proposal);
        assertOfficialAttachment(buyer());assertTrue(content(buyer(),"text/plain").contains(paymentUrl));assertTrue(content(buyer(),"text/plain").contains("Pendiente"));
    }
    @Test void nonBciEmailsHaveNoOfficialBciAttachmentOrPaymentButton() throws Exception {
        quote.getQuoterPlanData().setInsurerAlias("aseguradora5");provider.sendQuoteDetails(user,quote);
        assertFalse(content(buyer(),"text/html").contains("Continuar al pago en BCI"));
        for(var p:parts(buyer()))assertNotEquals(Part.ATTACHMENT,p.getDisposition());
    }
    @Test void invalidOrWrongProviderCannotSendOfficialBciEmail() {
        provider.sendBciQuoteDetails(user,quote,new BCIProposalResponse(false,proposal.proposalPdf(),paymentUrl));
        provider.sendBciQuoteDetails(user,quote,new BCIProposalResponse(true,proposal.proposalPdf(),"https://untrusted.invalid/pay"));
        quote.getQuoterPlanData().setInsurerAlias("aseguradora5");provider.sendBciQuoteDetails(user,quote,proposal);
        verifyNoInteractions(client);
    }
    @Test void smtpFailureDoesNotChangePendingStateOrPropagate() {
        doThrow(new org.springframework.mail.MailSendException("SMTP unavailable")).when(client).send(any(MimeMessage.class));
        assertDoesNotThrow(()->provider.sendBciQuoteDetails(user,quote,proposal));assertEquals("Pendiente",quote.getQuoterStatus());
    }
}
