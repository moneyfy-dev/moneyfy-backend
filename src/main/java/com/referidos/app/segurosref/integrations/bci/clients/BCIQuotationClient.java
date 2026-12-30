package com.referidos.app.segurosref.integrations.bci.clients;

import static com.referidos.app.segurosref.configs.PropertyConfig.LOGGER_MESSAGES;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.LocalDateTime;
import com.referidos.app.segurosref.integrations.bci.BciRut;
import com.referidos.app.segurosref.integrations.bci.dtos.BciQuoteContext;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import com.referidos.app.segurosref.integrations.bci.pojos.BCITokenCreatePojo;
import com.referidos.app.segurosref.integrations.bci.requests.BCIQuoteCarProdDetailOwnerRequest;
import com.referidos.app.segurosref.integrations.bci.requests.BCIQuoteCarProdDetailRequest;
import com.referidos.app.segurosref.integrations.bci.requests.BCIQuoteCarProdRequest;
import com.referidos.app.segurosref.integrations.bci.requests.BCIQuoteCarRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.referidos.app.segurosref.configs.JwtConfig;
import com.referidos.app.segurosref.dtos.quotation.QuotationPlanDto;
import com.referidos.app.segurosref.dtos.quotation.QuotationPlanCoverDto;
import com.referidos.app.segurosref.helpers.DataHelper;
import com.referidos.app.segurosref.integrations.bci.docs.BCIDocsHelper;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIQuotationDto;
import com.referidos.app.segurosref.integrations.bci.dtos.BCIQuotationPlanDto;
import com.referidos.app.segurosref.integrations.bci.pojos.BCIQuoteCarPojo;
import com.referidos.app.segurosref.integrations.bci.diagnostics.BciHttpEvidence;
import com.referidos.app.segurosref.models.BrandDataModel;
import com.referidos.app.segurosref.models.BrandInsurerModel;
import com.referidos.app.segurosref.models.BrandModel;
import com.referidos.app.segurosref.repositories.BrandRepository;

@Component
@RequiredArgsConstructor
public class BCIQuotationClient {

    @Autowired
    private BciHttpEvidence httpEvidence;

    private final BCIAuthClient bciAuthClient;

    @Value(value = "${bci.qa.base-url}")
    private String bciBaseUrl;

    @Transactional
    public Object[] quoteVehicle(int brandIdBCI, int modelIdBCI, int year, String purchaserId, String ownerId, Integer ownerAge) {
        BciRut purchaser;
        BciRut owner;
        try {
            purchaser = BciRut.parse(purchaserId);
            owner = BciRut.parse(ownerId);
            if (ownerAge == null || ownerAge < 1 || ownerAge > 120) throw new IllegalArgumentException("Edad del asegurado ausente o invalida");
        } catch (IllegalArgumentException e) {
            return new Object[] { 44, Map.of("responseBody", "", "responseOrError", "Se requiere RUT valido de comprador y propietario y bciTariff.ownerAge para BCI"), null };
        }
        // Crear token para realizar cotización y revisar respuesta
        BCITokenCreatePojo tokenCreateResponse = bciAuthClient.createToken();
        if (tokenCreateResponse.hasError()) {
            return new Object[] { tokenCreateResponse.getInternalErrorCode(),
                    Map.of("responseBody", tokenCreateResponse.getResponseBodyStr(), "responseOrError",
                            tokenCreateResponse.getStatusOrErrorStr()),
                    null };
        }
        // Realizar cotización en base al vehículo con token obtenido y revisar
        // respuesta
        String token = tokenCreateResponse.getToken();
        BCIQuoteCarPojo quoteCarResponse = this.quoteCar(token, brandIdBCI, modelIdBCI, year, purchaser, owner, ownerAge);
        if (quoteCarResponse.hasError()) {
            return new Object[] { quoteCarResponse.getInternalErrorCode(), Map.of("responseBody",
                    quoteCarResponse.getResponseBodyStr(), "responseOrError", quoteCarResponse.getStatusOrErrorStr()),
                    null };
        }
        // No hay error, se construye el DTO de servicio externo (BCI)
        BCIQuotationDto bciQuotationDto = this.buildBCIQuotationDto(quoteCarResponse);
        if (bciQuotationDto.hasError()) {
            return new Object[] { bciQuotationDto.getInternalErrorCode(), Map.of("responseBody", "", "responseOrError",
                    "No se han encontrado planes o ha ocurrido una excepción al construir el dto de la cotización."),
                    null };
        }
        // No hay error se construye objeto final que entiende aplicación interna (es
        // muy posible que se deba ajustar luego de coordinar con cambio de respuesta en
        // estructura).
        Object[] normalized = this.buildResponseQuotationBCI(bciQuotationDto);
        List<BciQuoteContext.Option> options = bciQuotationDto.getPlans().stream()
                .map(p -> new BciQuoteContext.Option(Integer.valueOf(p.getPlanId().substring(4)), p.getDeductibleId(),
                        p.getDeductibleDesc(), p.getInstallments(), p.getGrossValueUF(), p.getMonthlyPriceUF())).toList();
        BciQuoteContext context = new BciQuoteContext(bciQuotationDto.getStrNroCotizacion(), purchaser.canonical(),
                owner.canonical(), 2, LocalDateTime.now(), bciQuotationDto.getDtFinVigencia(), null, null, null, null, options, ownerAge, bciBaseUrl);
        return new Object[] { normalized[0], normalized[1], normalized[2], context };
    }

    // Endpoint para cotizar vehículo (BCI)
    @SuppressWarnings("null")
    private BCIQuoteCarPojo quoteCar(String token, int brandId, int modelId, int year, BciRut purchaser, BciRut owner, int ownerAge) {
        // Instanciamos el objeto que vamos a retornar al final del flujo
        BCIQuoteCarPojo bciPojoResult = new BCIQuoteCarPojo();
        ObjectMapper objectMapper = new ObjectMapper();
        // Variables de respaldo por si el exchange falla
        String responseJsonRaw = "";
        HttpStatusCode statusResponse = null;
        try {
            // Construcción de headers y url
            RestTemplate restTemplate = httpEvidence == null ? new RestTemplate() : httpEvidence.client();
            HttpHeaders headers = new HttpHeaders();
            headers.set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            headers.set(JwtConfig.HEADER_AUTHORIZATION, JwtConfig.PREFIX_TOKEN + token);
            String urlQuoteCar = bciBaseUrl + "/Tarificar";
            // Construir cuerpo de solicitud, objeto de entidad http y realizar petición
            BCIQuoteCarRequest requestQuoteCar = new BCIQuoteCarRequest(2, 10221656,
                    0, purchaser.number(), purchaser.dv(), 10221656,
                    List.of(new BCIQuoteCarProdRequest(22000653, 11, 12,
                            List.of(new BCIQuoteCarProdDetailRequest(brandId, modelId, year, 1, 2,
                                    new BCIQuoteCarProdDetailOwnerRequest(owner.number(), owner.dv(), ownerAge))))));
            HttpEntity<BCIQuoteCarRequest> entity = new HttpEntity<BCIQuoteCarRequest>(requestQuoteCar, headers);
            ResponseEntity<String> response = restTemplate.exchange(urlQuoteCar, HttpMethod.POST, entity, String.class);
            // Recuperamos los datos en crudo
            responseJsonRaw = response.getBody();
            statusResponse = response.getStatusCode();
            bciPojoResult.setResponseBodyStr(responseJsonRaw);
            bciPojoResult.setStatusOrErrorStr(statusResponse.toString());
            bciPojoResult.setStatusResponse(statusResponse);
            if (response.getStatusCode() == HttpStatus.OK) {
                if (responseJsonRaw != null) {
                    // Jackson actualiza el objeto existente inyectando los datos del JSON,
                    // manteniendo los setters de auditoría que tenía antes.
                    objectMapper.readerForUpdating(bciPojoResult).readValue(responseJsonRaw);
                }
                bciPojoResult.setInternalErrorCode(-1);
                return bciPojoResult;
            }
            LOGGER_MESSAGES.info("Respuesta no esperada al realizar cotización en servicio externo (BCI): "
                    + statusResponse.value());
            return new BCIQuoteCarPojo(43, responseJsonRaw, statusResponse.toString(), statusResponse);
        } catch (HttpStatusCodeException e) {
            // Manejo de errores 4xx & 5xx
            statusResponse = e.getStatusCode();
            bciPojoResult.setResponseBodyStr(e.getResponseBodyAsString());
            bciPojoResult.setStatusOrErrorStr("HTTP Error: " + statusResponse.value() + " - " + e.getStatusText());
            bciPojoResult.setStatusResponse(statusResponse);
            bciPojoResult.setInternalErrorCode(42);
            LOGGER_MESSAGES.info("Error HTTP de BCI | JSON de error: " + bciPojoResult.getResponseBodyStr());
            return bciPojoResult;
        } catch (Exception e) {
            // Error de Parseo o Red, es muy probable que se hayan recuperado datos de
            // respuesta
            bciPojoResult.setStatusOrErrorStr("Exception: " + e.getClass().getSimpleName() + " - " + e.getMessage());
            bciPojoResult.setInternalErrorCode(42);
            // Si la excepción ocurrió antes de obtener respuesta (ej. Timeout o Red),
            // evitamos que quede en null
            if (DataHelper.isNull(bciPojoResult.getResponseBodyStr())) {
                bciPojoResult.setResponseBodyStr("No se alcanzó a obtener respuesta del servidor externo.");
            }
            LOGGER_MESSAGES.info("Excepción al realizar cotización en servicio externo (BCI): "
                    + bciPojoResult.getStatusOrErrorStr());
            return bciPojoResult;
        }
    }

    // Construir DTO para respuesta de cotización de BCI
    private BCIQuotationDto buildBCIQuotationDto(BCIQuoteCarPojo quoteCarResponse) {
        try {
            if (!Boolean.TRUE.equals(quoteCarResponse.getBoolEstado())) return new BCIQuotationDto(44);
            BCIQuoteCarPojo.Resultado resultado = quoteCarResponse.getResultado();
            if (resultado == null) {
                LOGGER_MESSAGES.info("No se encontró resultado en la cotización de BCI");
                return new BCIQuotationDto(44);
            }

            Integer idCotizacion = resultado.getIntNroTarificacion();
            String nroCotizacion = resultado.getStrNroCotizacion();
            String vigenciaCotizacion = resultado.getDtFinVigencia();
            BigDecimal tasaCambioUF = resultado.getDecTasaDeCambioUF();
            BigDecimal iva = resultado.getDecIva();

            List<BCIQuoteCarPojo.ProductoWrapper> productos = resultado.getLstProductos();
            if (productos == null || productos.isEmpty()) {
                LOGGER_MESSAGES.info("No se encontraron productos en la cotización de BCI");
                return new BCIQuotationDto(44);
            }

            BCIQuoteCarPojo.ProductoWrapper prodWrapper = productos.get(0);
            BigDecimal tasaInteresCuota = prodWrapper.getDecTasaInteresCuota();
            Integer cantidadCuotas = 0;
            if (prodWrapper.getProducto() != null) {
                cantidadCuotas = prodWrapper.getProducto().getIntCantidadCuotas();
            }

            Integer rutCliente = null;
            String rutDV = null;
            Integer idMarca = null;
            Integer idModelo = null;
            Integer anioVehiculo = null;

            List<BCIQuoteCarPojo.TarifaVehiculo> tarifaVehiculos = prodWrapper.getLstTarifaVehiculos();
            if (tarifaVehiculos != null && !tarifaVehiculos.isEmpty()) {
                BCIQuoteCarPojo.TarifaVehiculo tv = tarifaVehiculos.get(0);
                idMarca = tv.getIntMarca();
                idModelo = tv.getIntModelo();
                anioVehiculo = tv.getIntAno();
                if (tv.getPropietario() != null) {
                    rutCliente = tv.getPropietario().getIntRut();
                    rutDV = tv.getPropietario().getStrDv();
                }
            }

            BCIQuotationDto bciQuotationDto = new BCIQuotationDto(
                    idCotizacion, nroCotizacion, vigenciaCotizacion, tasaCambioUF, iva,
                    rutCliente, rutDV, idMarca, idModelo, anioVehiculo, cantidadCuotas,
                    tasaInteresCuota, null);

            List<BCIQuotationPlanDto> plans = new ArrayList<>();
            for (BCIQuoteCarPojo.ProductoWrapper pw : productos) {
                if (pw.getProducto() == null)
                    continue;
                Integer planId = pw.getProducto().getIntCodigoProducto();
                String planName = pw.getProducto().getNombreProducto();

                List<BCIQuoteCarPojo.TarifaVehiculo> tvs = pw.getLstTarifaVehiculos();
                if (tvs == null || tvs.isEmpty())
                    continue;

                BCIQuoteCarPojo.TarifaVehiculo tv = tvs.get(0);
                if (tv.getEstadoTarifa() == null || tv.getEstadoTarifa().getCodigo() == null
                        || (tv.getEstadoTarifa().getCodigo() != 0 && tv.getEstadoTarifa().getCodigo() != 1)) continue;
                if (tv.getLstTarifa() == null)
                    continue;

                String planIdStr = "BCI_" + planId;

                for (BCIQuoteCarPojo.Tarifa t : tv.getLstTarifa()) {
                    Integer deductibleId = t.getIntIdDeducible();
                    Integer deductibleValue = t.getIntUfDeducible() != null ? t.getIntUfDeducible()
                            : this.getDeductible(deductibleId);
                    String uniqueValue = planIdStr + "_" + deductibleValue;
                    String deductibleDescription = "No definido";
                    if (deductibleValue != null && deductibleValue != -1) {
                        deductibleDescription = deductibleValue == 0 ? "Sin Deducible"
                                : "Deducible " + deductibleValue + " UF";
                    }

                    BigDecimal netValueUF = t.getDecValorNetoUfConInteres();
                    BigDecimal grossValueUF = t.getDecValorBrutoUfConInteres();
                    BigDecimal taxValueUF = t.getDecImpuestoConInteres();
                    BigDecimal monthlyValue = t.getIntValorCuotaPesos();
                    BigDecimal monthlyValueUF = t.getIntValorCuotaUf();

                    plans.add(new BCIQuotationPlanDto(uniqueValue, planIdStr, planName, deductibleValue,
                            deductibleDescription, netValueUF, grossValueUF, taxValueUF, monthlyValue, monthlyValueUF,
                            new java.util.HashSet<>(), deductibleId, pw.getProducto().getIntCantidadCuotas()));
                }
            }

            if (plans.isEmpty()) {
                LOGGER_MESSAGES.info("No se han encontrado planes al construir el dto de la cotización de BCI");
                return new BCIQuotationDto(44);
            }

            bciQuotationDto.setPlans(plans);
            bciQuotationDto.setInternalErrorCode(-1);
            return bciQuotationDto;
        } catch (Exception e) {
            LOGGER_MESSAGES.info("Error de excepción al construir el dto de la cotización de BCI: " + e.getMessage());
            return new BCIQuotationDto(45);
        }
    }

    private Object[] buildResponseQuotationBCI(BCIQuotationDto bciQuotationDto) {
        List<QuotationPlanDto> plansDto = new ArrayList<>();
        for (BCIQuotationPlanDto bciQuotationPlan : bciQuotationDto.getPlans()) {
            Set<QuotationPlanCoverDto> coveragesDto = BCIDocsHelper
                    .buildCoveragesForSolucionMovil2(bciQuotationPlan.getDeductible());

            plansDto.add(new QuotationPlanDto(
                    bciQuotationPlan.getUniquePlan(),
                    bciQuotationPlan.getPlanId(),
                    bciQuotationPlan.getPlanName(),
                    bciQuotationDto.getTasaCambioUF(),
                    bciQuotationPlan.getGrossValueUF(),
                    bciQuotationPlan.getInstallments(),
                    bciQuotationPlan.getMonthlyPriceUF(),
                    bciQuotationPlan.getMonthlyPrice(),
                    bciQuotationPlan.getDeductible(),
                    bciQuotationPlan.getDeductibleDesc(),
                    BigDecimal.ZERO, // descuento
                    BCIDocsHelper.getStolenVehicle(),
                    BCIDocsHelper.getTotalLoss(),
                    BCIDocsHelper.getDamageThirdParty(),
                    BCIDocsHelper.getWorkshopType(),
                    bciQuotationDto.getIntNroTarificacion(),
                    bciQuotationDto.getStrNroCotizacion(),
                    bciQuotationDto.getDtFinVigencia(),
                    "", // dealTokenFDI
                    null, // itemIdFDI
                    null, // quotationIdFDI
                    "", // FIDId
                    "", // expiryDateFDI
                    null, // brokerageUfFDI
                    "", // vehicleReplacementFDI
                    null, // inspectionRequiredFDI
                    null, // monthlyPremiumFDI
                    "", // paymentPlanFDI
                    "", // quotationPeriodFDI
                    "", // paymentWayFDI
                    coveragesDto));
        }
        return new Object[] { -1, null, plansDto };
    }

    private Integer getDeductible(Integer deductibleId) {
        return (deductibleId == 1) ? 0
                : (deductibleId == 2) ? 3
                        : (deductibleId == 3) ? 5
                                : (deductibleId == 4) ? 7
                                        : (deductibleId == 5) ? 10
                                                : (deductibleId == 6) ? 20 : (deductibleId == 7) ? 15 : -1;
    }

    // Flujo para realizar la búsqueda de id de modelo y id de marca de aseguradora
    // (en este caso BCI), pero esta ajustado para que sea flexible, porque se envía
    // nombre de aseguradora por parámetro.
    public Object[] findBrandAndModelId(BrandRepository brandRepository, String insurer, String brand, String model) {
        List<BrandModel> brandsDB = brandRepository.findAll();
        String errorMessage = "";
        int brandId = 0;

        BrandModel matchedBrand = this.findBestBrandMatch(brandsDB, brand);
        if (matchedBrand == null) {
            errorMessage = "No existe la marca consulta en la BD: " + brand;
            return new Object[] { "2", errorMessage, 0, 0 };
        }

        boolean isInsurerBrandId = false;
        for (BrandInsurerModel insurerBrandId : matchedBrand.getInsurersId()) {
            String insurerNameForBrandIdDB = insurerBrandId.getName();
            if (insurer.equals(insurerNameForBrandIdDB)) {
                isInsurerBrandId = true;
                brandId = insurerBrandId.getId();
                break;
            }
        }

        if (!isInsurerBrandId) {
            errorMessage = "Existe la marca, pero no se encontro el id de la marca en la aseguradora: " + insurer;
            return new Object[] { "3", errorMessage, 0, 0 };
        }

        BrandDataModel matchedModel = this.findBestModelMatch(matchedBrand.getModels(), model);
        if (matchedModel == null) {
            errorMessage = "No existe el modelo consultado en la BD: " + model;
            return new Object[] { "4", errorMessage, 0, 0 };
        }

        for (BrandInsurerModel insurerModelId : matchedModel.getInsurersId()) {
            String insurerNameForModelIdDB = insurerModelId.getName();
            if (insurer.equals(insurerNameForModelIdDB)) {
                return new Object[] { "", "", brandId, insurerModelId.getId() };
            }
        }

        errorMessage = "Existe el modelo, pero no se encontro el id del modelo en la aseguradora: "
                + insurer;
        return new Object[] { "5", errorMessage, 0, 0 };
    }

    private BrandModel findBestBrandMatch(List<BrandModel> brands, String requestedBrand) {
        BrandModel bestMatch = null;
        int bestScore = 0;

        for (BrandModel brandDB : brands) {
            int score = this.computeMatchScore(requestedBrand, brandDB.getBrand());
            if (score > bestScore) {
                bestScore = score;
                bestMatch = brandDB;
            }
        }

        return bestMatch;
    }

    private BrandDataModel findBestModelMatch(List<BrandDataModel> models, String requestedModel) {
        BrandDataModel bestMatch = null;
        int bestScore = 0;

        for (BrandDataModel modelDB : models) {
            int score = this.computeMatchScore(requestedModel, modelDB.getModel());
            if (score > bestScore) {
                bestScore = score;
                bestMatch = modelDB;
            }
        }

        return bestMatch;
    }

    private int computeMatchScore(String requestedValue, String candidateValue) {
        String normalizedRequested = this.normalizeCatalogValue(requestedValue);
        String normalizedCandidate = this.normalizeCatalogValue(candidateValue);

        if (normalizedRequested.isEmpty() || normalizedCandidate.isEmpty()) {
            return 0;
        }

        String compactRequested = normalizedRequested.replace(" ", "");
        String compactCandidate = normalizedCandidate.replace(" ", "");

        if (normalizedRequested.equals(normalizedCandidate) || compactRequested.equals(compactCandidate)) {
            return 10000;
        }

        if (compactCandidate.contains(compactRequested) || compactRequested.contains(compactCandidate)) {
            return 5000 - Math.abs(compactCandidate.length() - compactRequested.length());
        }

        String[] requestedTokens = normalizedRequested.split(" ");
        String[] candidateTokens = normalizedCandidate.split(" ");
        int sharedTokens = 0;
        int sharedChars = 0;

        for (String candidateToken : candidateTokens) {
            if (candidateToken.isBlank()) {
                continue;
            }

            for (String requestedToken : requestedTokens) {
                if (!requestedToken.isBlank() && candidateToken.equals(requestedToken)) {
                    sharedTokens++;
                    sharedChars += candidateToken.length();
                    break;
                }
            }
        }

        if (sharedTokens == 0) {
            return 0;
        }

        return (sharedTokens * 100) + (sharedChars * 10)
                - Math.abs(candidateTokens.length - requestedTokens.length);
    }

    private String normalizeCatalogValue(String value) {
        if (value == null) {
            return "";
        }

        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toUpperCase()
                .replaceAll("[^A-Z0-9]+", " ")
                .trim();
    }

}
