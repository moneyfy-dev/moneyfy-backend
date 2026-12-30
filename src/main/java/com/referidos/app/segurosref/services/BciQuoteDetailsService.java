package com.referidos.app.segurosref.services;

import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import com.referidos.app.segurosref.helpers.ResponseHelper;
import com.referidos.app.segurosref.integrations.bci.BciRut;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.repositories.UserRepository;
import com.referidos.app.segurosref.requests.*;

@Service
@RequiredArgsConstructor
public class BciQuoteDetailsService {
    private static final List<String> EDITABLE = List.of("Iniciando", "Cotizando", "Recopilando");
    private final UserRepository users;
    private final MongoTemplate mongo;
    private final BciProposalService proposals;

    public ResponseEntity<?> get(String quoterId, String email) {
        var quote = find(quoterId, email);
        if (quote == null) return ResponseHelper.notFound("Cotizacion no encontrada");
        if (!isBci(quote)) return ResponseHelper.preconditionMap("La cotizacion pertenece a otra aseguradora", Map.of());
        try { return ResponseHelper.ok("requisitos BCI", status(quote, merge(quote, null))); }
        catch (IllegalArgumentException e) { return ResponseHelper.preconditionMap(e.getMessage(), Map.of()); }
    }

    public ResponseEntity<?> complete(CompleteBciQuoteRequest request, String email) {
        if (request == null) return ResponseHelper.badRequest("Solicitud requerida", null);
        var quote = find(request.quoterId(), email);
        if (quote == null) return ResponseHelper.notFound("Cotizacion no encontrada");
        if (!isBci(quote)) return ResponseHelper.preconditionMap("La cotizacion pertenece a otra aseguradora", Map.of());
        if (!EDITABLE.contains(quote.getQuoterStatus()) || proposals.isReserved(quote)) {
            return ResponseHelper.locked("La cotizacion no admite cambios BCI", null);
        }
        BciCompletionData data;
        try { data = merge(quote, request); }
        catch (IllegalArgumentException e) { return ResponseHelper.preconditionMap(e.getMessage(), Map.of()); }
        // Positional, optimistic update: never replace a whole user or touch wallet/other quotations.
        var element = Criteria.where("quoterId").is(new ObjectId(quote.getQuoterId()))
                .and("quoterStatus").is(quote.getQuoterStatus()).and("updatedDate").is(quote.getUpdatedDate());
        var query = Query.query(Criteria.where("personalData.email").is(email).and("quoters").elemMatch(element));
        var update = new Update().set("quoters.$.bciCompletionData", data)
                .set("quoters.$.updatedDate", LocalDateTime.now());
        if (mongo.updateFirst(query, update, UserModel.class).getMatchedCount() != 1) {
            return ResponseHelper.response("La cotizacion cambio; vuelva a consultarla", 409, Map.of());
        }
        return ResponseHelper.ok("datos BCI guardados", status(quote, data));
    }

    private QuoterModel find(String id, String email) {
        if (id == null || !ObjectId.isValid(id)) return null;
        return users.findByPersonalData_Email(email).stream().flatMap(u -> u.getQuoters().stream())
                .filter(q -> id.equals(q.getQuoterId())).findFirst().orElse(null);
    }

    private boolean isBci(QuoterModel quote) {
        var p = quote.getQuoterPlanData();
        return p == null || p.getInsurerAlias() == null || p.getInsurerAlias().isBlank()
                || "aseguradora4".equals(p.getInsurerAlias());
    }

    BciCompletionData merge(QuoterModel quote, CompleteBciQuoteRequest request) {
        var saved = quote.getBciCompletionData();
        var tariff = request == null ? null : request.bciTariff();
        var context = quote.getBciQuoteContext();
        String known = knownOwner(quote);
        String owner = tariff != null && tariff.ownerRut() != null ? BciRut.parse(tariff.ownerRut()).canonical()
                : context != null ? context.ownerRut() : saved != null && saved.ownerRut() != null ? saved.ownerRut() : known;
        if (owner != null) owner = BciRut.parse(owner).canonical();
        if (known != null && owner != null && !BciRut.parse(known).canonical().equals(owner)) {
            throw new IllegalArgumentException("El RUT no coincide con el propietario guardado");
        }
        Integer age = tariff != null && tariff.ownerAge() != null ? tariff.ownerAge()
                : context != null && context.ownerAge() != null ? context.ownerAge() : saved == null ? null : saved.ownerAge();
        if (age != null && (age < 1 || age > 120)) throw new IllegalArgumentException("Edad BCI fuera de rango (1..120)");
        if (context != null && ((owner != null && !owner.equals(context.ownerRut()))
                || (context.ownerAge() != null && !Objects.equals(age, context.ownerAge())))) {
            throw new IllegalArgumentException("No se puede cambiar identidad o edad de una tarifa; debe volver a cotizar");
        }
        var old = saved == null || saved.proposal() == null ? new BciProposalDetails(null, null, null, null, null) : saved.proposal();
        var incoming = request == null || request.bciProposal() == null ? new BciProposalDetails(null, null, null, null, null) : request.bciProposal();
        var proposal = new BciProposalDetails(value(incoming.regionId(), old.regionId()), value(incoming.communeId(), old.communeId()),
                value(incoming.contractorAddress(), old.contractorAddress()), value(incoming.insuredPhone(), old.insuredPhone()),
                value(incoming.insuredEmail(), old.insuredEmail()), value(incoming.contractorPhone(), old.contractorPhone()),
                value(incoming.contractorEmail(), old.contractorEmail()));
        if (proposal.regionId() != null && proposal.regionId() <= 0) throw new IllegalArgumentException("regionId BCI invalido");
        if (proposal.communeId() != null && proposal.communeId() <= 0) throw new IllegalArgumentException("communeId BCI invalido");
        text(proposal.contractorAddress(), 50, "contractorAddress");
        text(proposal.insuredEmail(), 40, "insuredEmail");
        if (proposal.insuredEmail() != null && !proposal.insuredEmail().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalArgumentException("insuredEmail invalido");
        }
        if (proposal.insuredPhone() != null && !validPhone(proposal.insuredPhone())) throw new IllegalArgumentException("insuredPhone invalido");
        if (proposal.contractorEmail() != null && !validEmail(proposal.contractorEmail())) throw new IllegalArgumentException("contractorEmail invalido");
        if (proposal.contractorPhone() != null && !validPhone(proposal.contractorPhone())) throw new IllegalArgumentException("contractorPhone invalido");
        return new BciCompletionData(owner, age, proposal);
    }

    private String knownOwner(QuoterModel quote) {
        var purchaser = quote.getQuoterPurchaserData();
        if (purchaser != null && "0".equals(purchaser.getOwnerRelationOption())) return blankToNull(purchaser.getPersonalId());
        return quote.getQuoterOwnerData() == null ? null : blankToNull(quote.getQuoterOwnerData().getPersonalId());
    }

    Map<String, Object> status(QuoterModel quote, BciCompletionData data) {
        var fields = new LinkedHashMap<String, Object>();
        var missing = new ArrayList<String>();
        require(fields, missing, "bciTariff.ownerRut", data.ownerRut(), "No requerido si se recupera del propietario/comprador");
        require(fields, missing, "bciTariff.ownerAge", data.ownerAge(), "Edad real del asegurado antes de tarificar");
        var p = data.proposal();
        require(fields, missing, "bciProposal.regionId", p.regionId(), "ID del catalogo BCI");
        require(fields, missing, "bciProposal.communeId", p.communeId(), "ID del catalogo BCI para la region");
        require(fields, missing, "bciProposal.contractorAddress", p.contractorAddress(), "Domicilio del contratante; no se asume el de inspeccion");
        boolean same = false;
        var buyer = quote.getQuoterPurchaserData();
        try { same = buyer != null && data.ownerRut() != null && BciRut.parse(buyer.getPersonalId()).canonical().equals(data.ownerRut()); }
        catch (IllegalArgumentException ignored) { }
        String phone = p.insuredPhone() != null ? p.insuredPhone() : same ? (p.contractorPhone() == null ? buyer.getPhone() : p.contractorPhone()) : null;
        String email = p.insuredEmail() != null ? p.insuredEmail() : same ? (p.contractorEmail() == null ? buyer.getEmail() : p.contractorEmail()) : null;
        require(fields, missing, "bciProposal.insuredPhone", validPhone(phone) ? phone : null,
                same ? "Reutilizado del comprador si es valido; puede completarlo aqui" : "Contacto propio del asegurado tercero");
        require(fields, missing, "bciProposal.insuredEmail", validEmail(email) ? email : null,
                same ? "Reutilizado del comprador si es valido; puede completarlo aqui" : "Contacto propio del asegurado tercero");
        String contractorPhone = p.contractorPhone() != null ? p.contractorPhone() : buyer == null ? null : buyer.getPhone();
        String contractorEmail = p.contractorEmail() != null ? p.contractorEmail() : buyer == null ? null : buyer.getEmail();
        require(fields, missing, "bciProposal.contractorPhone", validPhone(contractorPhone) ? contractorPhone : null,
                "Reutilizado del comprador si es valido; obligatorio completarlo si falta");
        require(fields, missing, "bciProposal.contractorEmail", validEmail(contractorEmail) ? contractorEmail : null,
                "Reutilizado del comprador si es valido; obligatorio completarlo si falta");
        var steps = new ArrayList<String>();
        if (quote.getBciQuoteContext() == null) steps.add("SEARCH_BCI_PLAN_REQUIRED");
        if (!"Recopilando".equals(quote.getQuoterStatus())) steps.add("SELECT_BCI_PLAN_REQUIRED");
        if (missing.isEmpty() && steps.isEmpty()) {
            try { proposals.buildRequest(quote, p); }
            catch (IllegalArgumentException e) { steps.add(e.getMessage()); }
        }
        boolean editable = EDITABLE.contains(quote.getQuoterStatus()) && !proposals.isReserved(quote);
        if (!editable) steps.add("QUOTE_LOCKED");
        return Map.of("quoterId", quote.getQuoterId(), "fields", fields, "missingRequiredFields", missing,
                "dataComplete", missing.isEmpty(), "readyToSubmit", missing.isEmpty() && steps.isEmpty(),
                "pendingSteps", steps, "editable", editable, "saved", data);
    }

    private void require(Map<String, Object> fields, List<String> missing, String name, Object value, String rule) {
        boolean absent = value == null || value instanceof String s && s.isBlank();
        fields.put(name, Map.of("requiresInput", absent, "rule", rule));
        if (absent) missing.add(name);
    }
    private static <T> T value(T supplied, T saved) { return supplied == null ? saved : supplied; }
    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }
    private static void text(String value, int max, String name) {
        if (value != null && (value.isBlank() || value.strip().length() > max || value.chars().anyMatch(Character::isISOControl))) {
            throw new IllegalArgumentException(name + " ausente o fuera de longitud");
        }
    }
    private static boolean validPhone(String value) {
        if (value == null) return false;
        String normalized = value.replaceAll("[ +()-]", "");
        if (normalized.startsWith("56") && normalized.length() == 11) normalized = normalized.substring(2);
        return normalized.matches("9[0-9]{8}");
    }
    private static boolean validEmail(String value) {
        return value != null && value.length() <= 40 && value.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
    }
}
