package com.referidos.app.segurosref.services;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.referidos.app.segurosref.integrations.bci.BciProposalException;
import com.referidos.app.segurosref.integrations.bci.BciRut;
import com.referidos.app.segurosref.integrations.bci.clients.BCIAuthClient;
import com.referidos.app.segurosref.integrations.bci.clients.BCIProposalClient;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIProposalResponse;
import com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext;
import com.referidos.app.segurosref.integrations.bci.requests.BCIProposalRequest;
import com.referidos.app.segurosref.models.BciProposalAttempt;
import com.referidos.app.segurosref.models.QuoterModel;
import com.referidos.app.segurosref.repositories.BciProposalAttemptRepository;
import com.referidos.app.segurosref.requests.BciProposalDetails;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BciProposalService {
    private final BCIAuthClient auth;
    private final BCIProposalClient client;
    private final BciProposalAttemptRepository attempts;

    @Value("${bci.proposal.enabled:false}") private boolean enabled;
    @Value("${bci.proposal.branch:G}") private String branch;
    @Value("${bci.qa.base-url}") private String baseUrl;

    public boolean isEnabled() { return enabled; }

    public String environment() {
        if ("https://apigw.qa.bciseguros.cl/ApiCotizadores".equals(baseUrl)) return "QA1";
        if ("https://apigwp.bciseguros.cl/ApiCotizadores".equals(baseUrl)) return "QA2";
        return "CUSTOM";
    }

    public boolean isReserved(QuoterModel quote) {
        return quote.getBciQuoteContext() != null
                && attempts.existsById(quote.getBciQuoteContext().quotationId());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BCIProposalResponse issue(String userId, QuoterModel quote, String transactionId, BciProposalDetails details) {
        if (!enabled) throw new BciProposalException("Emision de propuestas BCI deshabilitada por configuracion");
        BCIProposalRequest request;
        String token;
        try {
            request = buildRequest(quote, details);
            if (attempts.existsById(request.str_NroCotizacion())) {
                throw new BciProposalException("La propuesta BCI ya tiene un intento; requiere conciliacion antes de continuar");
            }
            var generated = auth.createToken();
            if (generated == null || generated.hasError() || generated.getToken() == null || generated.getToken().isBlank()) {
                throw new BciProposalException("No fue posible obtener un token BCI valido");
            }
            token = generated.getToken();
            client.validateCommune(token, details.regionId(), details.communeId());
        } catch (BciProposalException e) { throw e; }
        catch (IllegalArgumentException e) { throw new BciProposalException(e.getMessage()); }
        catch (RuntimeException e) { throw new BciProposalException("No fue posible validar los antecedentes BCI; no se envio propuesta"); }

        BciProposalAttempt attempt = new BciProposalAttempt(request.str_NroCotizacion(), userId,
                quote.getQuoterId(), transactionId, "SUBMITTING", LocalDateTime.now(), null);
        try { attempts.insert(attempt); }
        catch (DuplicateKeyException e) {
            throw new BciProposalException("Ya existe un intento de propuesta BCI; no se repetira la emision");
        }

        BCIProposalResponse response;
        long submittedAt = System.nanoTime();
        try { response = client.submit(token, request); }
        catch (RuntimeException e) {
            // Only class names and elapsed time: never log exception messages, bodies or credentials.
            Throwable cause = e;
            for (int depth = 0; depth < 8 && cause.getCause() != null; depth++) cause = cause.getCause();
            com.referidos.app.segurosref.configs.PropertyConfig.LOGGER_MESSAGES.info(
                    "BCI_PROPOSAL_UNKNOWN quoterId=" + quote.getQuoterId()
                    + " elapsedMs=" + (System.nanoTime() - submittedAt) / 1_000_000
                    + " exception=" + e.getClass().getSimpleName() + " cause=" + cause.getClass().getSimpleName());
            attempts.save(attempt.withResult("UNKNOWN", null));
            throw new BciProposalException("Resultado de propuesta BCI desconocido; requiere conciliacion y no se reintentara automaticamente");
        }
        if (!BCIProposalClient.isComplete(response)) {
            String state = response != null && Boolean.FALSE.equals(response.accepted()) ? "REJECTED" : "UNKNOWN";
            attempts.save(attempt.withResult(state, null));
            throw new BciProposalException(state.equals("REJECTED")
                    ? "BCI rechazo la propuesta; no se generaron comisiones"
                    : "BCI no entrego una propuesta completa; requiere conciliacion");
        }
        // Persist the remote result before any wallet changes. Never automatically replay local writes.
        attempts.save(attempt.withResult("FINALIZING", response));
        return response;
    }

    public Map<String, Object> existing(String userId, QuoterModel quote) {
        if (quote.getBciQuoteContext() == null) return Map.of();
        return attempts.findById(quote.getBciQuoteContext().quotationId())
                .filter(a -> userId.equals(a.userId()) && quote.getQuoterId().equals(a.quoterId()) && a.response() != null)
                .map(a -> Map.<String, Object>of("bciProposal", a.response())).orElse(Map.of());
    }

    public BCIProposalRequest buildRequest(QuoterModel quote, BciProposalDetails details) {
        if (details == null || details.regionId() == null || details.regionId() <= 0
                || details.communeId() == null || details.communeId() <= 0) {
            throw new IllegalArgumentException("Se requieren bciProposal.regionId y communeId del catalogo BCI");
        }
        var context = quote.getBciQuoteContext();
        var plan = quote.getQuoterPlanData();
        var purchaser = quote.getQuoterPurchaserData();
        var owner = quote.getQuoterOwnerData();
        var car = quote.getQuoterCarData();
        if (context == null) throw new IllegalArgumentException("La cotizacion requiere una nueva tarificacion BCI verificable");
        if (baseUrl != null && !baseUrl.equals(context.sourceBaseUrl())) {
            throw new IllegalArgumentException("La tarifa pertenece a otro ambiente BCI o no identifica su origen; debe volver a cotizar");
        }
        if (plan == null || purchaser == null || owner == null || car == null) throw new IllegalArgumentException("Cotizacion BCI incompleta");
        if (context.obtainedAt() == null || context.obtainedAt().plusDays(30).isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("La cotizacion BCI esta vencida; debe volver a cotizar");
        }
        try {
            if (context.expiresAt() == null || !OffsetDateTime.parse(context.expiresAt()).isAfter(OffsetDateTime.now())) {
                throw new IllegalArgumentException("La cotizacion BCI esta vencida; debe volver a cotizar");
            }
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("No fue posible validar la vigencia BCI; debe volver a cotizar");
        }
        BciRut payerRut = BciRut.parse(purchaser.getPersonalId());
        String ownerId = owner.getPersonalId();
        if ((ownerId == null || ownerId.isBlank()) && "0".equals(purchaser.getOwnerRelationOption())) ownerId = purchaser.getPersonalId();
        BciRut ownerRut = BciRut.parse(ownerId);
        if (!payerRut.canonical().equals(context.purchaserRut()) || !ownerRut.canonical().equals(context.ownerRut())
                || !Objects.equals(plan.getStrNroCotizacionBCI(), context.quotationId())
                || !Objects.equals(car.getPpu(), context.plate()) || !Objects.equals(car.getBrand(), context.brand())
                || !Objects.equals(car.getModel(), context.model()) || !Objects.equals(car.getYear(), context.year())) {
            throw new IllegalArgumentException("Los antecedentes no coinciden con la tarificacion BCI; debe volver a cotizar");
        }
        String product = plan.getQuoterPlanId();
        if (product != null && product.startsWith("BCI_")) product = product.substring(4);
        final String selectedProduct = product;
        var matches = context.options().stream().filter(option -> matchesProductKey(selectedProduct, option)
                && Objects.equals(option.deductibleDescription(), plan.getDeductibleDesc())
                && Objects.equals(option.installments(), plan.getTotalMonths())
                && option.grossPriceUF() != null && plan.getGrossPriceUF() != null
                && option.grossPriceUF().compareTo(plan.getGrossPriceUF()) == 0
                && option.monthlyPriceUF() != null && plan.getMonthlyPriceUF() != null
                && option.monthlyPriceUF().compareTo(plan.getMonthlyPriceUF()) == 0).toList();
        if (matches.size() != 1) throw new IllegalArgumentException("El producto, deducible, cuotas o precio no coinciden con una tarifa BCI");
        BciQuoteContext.Option option = matches.get(0);
        if (option.deductibleId() == null || option.deductibleId() < 1 || option.deductibleId() > 7
                || context.paymentMethod() == null || context.paymentMethod() < 1 || context.paymentMethod() > 4
                || option.installments() == null || option.installments() < 1 || option.installments() > 99) {
            throw new IllegalArgumentException("Tarifa BCI incompleta");
        }
        // Contado permits one installment (guide error 27). Never change a quoted payment method here.
        if (context.paymentMethod() == 3 && option.installments() != 1) throw new IllegalArgumentException("Pago contado BCI requiere una cuota");
        boolean same = payerRut.equals(ownerRut);
        String insuredName = same && (owner.getName() == null || owner.getName().isBlank()) ? purchaser.getName() : owner.getName();
        String insuredSurnames = same && (owner.getPaternalSurname() == null || owner.getPaternalSurname().isBlank())
                ? surnames(purchaser.getPaternalSurname(), purchaser.getMaternalSurname()) : surnames(owner.getPaternalSurname(), owner.getMaternalSurname());
        String insuredPhone = details.insuredPhone() == null && same ? (details.contractorPhone() == null ? purchaser.getPhone() : details.contractorPhone()) : details.insuredPhone();
        String insuredEmail = details.insuredEmail() == null && same ? (details.contractorEmail() == null ? purchaser.getEmail() : details.contractorEmail()) : details.insuredEmail();
        return new BCIProposalRequest(text(context.quotationId(), 32, "numero de cotizacion"), option.productId(),
                option.deductibleId(), option.installments(), context.paymentMethod(), text(branch, 1, "sucursal"),
                new BCIProposalRequest.Insured(text(insuredName, 20, "nombre asegurado"), text(insuredSurnames, 20, "apellidos asegurado"),
                        phone(insuredPhone), email(insuredEmail)),
                new BCIProposalRequest.Contractor(text(purchaser.getName(), 20, "nombre contratante"),
                        text(surnames(purchaser.getPaternalSurname(), purchaser.getMaternalSurname()), 20, "apellidos contratante"),
                        phone(details.contractorPhone() == null ? purchaser.getPhone() : details.contractorPhone()),
                        email(details.contractorEmail() == null ? purchaser.getEmail() : details.contractorEmail()), payerRut.number(), payerRut.dv(), details.communeId(),
                        text(details.contractorAddress(), 50, "direccion contratante")),
                new BCIProposalRequest.Vehicle(text(car.getPpu(), 6, "patente"), text(car.getChassisNum(), 20, "chasis"),
                        text(car.getEngineNum(), 20, "motor"), text(car.getColour(), 10, "color")));
    }

    // The web row key includes deductible UF; it is not a different insurer product.
    // Accept it only when the complete key matches the server-owned tariff option.
    private boolean matchesProductKey(String selected, BciQuoteContext.Option option) {
        String product = String.valueOf(option.productId());
        if (product.equals(selected)) return true;
        String description = option.deductibleDescription();
        String uf = "Sin Deducible".equals(description) ? "0"
                : description != null && description.matches("Deducible [0-9]+ UF")
                ? description.substring(10, description.length() - 3) : null;
        return uf != null && (product + "_" + uf).equals(selected);
    }

    private String text(String value, int max, String field) {
        if (value == null || value.isBlank() || value.strip().length() > max || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Campo BCI ausente o fuera de longitud: " + field);
        }
        return value.strip();
    }

    private String surnames(String paternal, String maternal) {
        return ((paternal == null ? "" : paternal.strip()) + " " + (maternal == null ? "" : maternal.strip())).strip();
    }

    private Integer phone(String value) {
        String normalized = value == null ? "" : value.replaceAll("[ +()-]", "");
        if (normalized.startsWith("56") && normalized.length() == 11) normalized = normalized.substring(2);
        if (!normalized.matches("9[0-9]{8}")) throw new IllegalArgumentException("Celular BCI invalido");
        return Integer.valueOf(normalized);
    }

    private String email(String value) {
        String result = text(value, 40, "correo");
        if (!result.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw new IllegalArgumentException("Correo BCI invalido");
        return result;
    }
}
