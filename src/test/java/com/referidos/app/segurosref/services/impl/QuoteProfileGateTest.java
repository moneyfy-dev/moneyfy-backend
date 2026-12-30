package com.referidos.app.segurosref.services.impl;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.bson.types.ObjectId;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.referidos.app.segurosref.repositories.*;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.requests.*;
import com.referidos.app.segurosref.helpers.QuoterHelper;
import com.referidos.app.segurosref.validators.QuoterValidator;
import com.referidos.app.segurosref.integrations.bci.clients.*;
import com.referidos.app.segurosref.integrations.fdi.clients.FDIQuotationClient;
import com.referidos.app.segurosref.integrations.email.providers.EmailAppProvider;
import com.referidos.app.segurosref.services.*;
class QuoteProfileGateTest {
 private final UserRepository users=mock(UserRepository.class);private final InsurerRepository insurers=mock(InsurerRepository.class);
 private final BCIQuotationClient bci=mock(BCIQuotationClient.class);private final BCIVehicleClient vehicles=mock(BCIVehicleClient.class);private final FDIQuotationClient fdi=mock(FDIQuotationClient.class);
 private final QuoterServiceImpl service=new QuoterServiceImpl(users,insurers,mock(BrandRepository.class),mock(PlanRepository.class),mock(TransactionRepository.class),mock(ReferredRepository.class),mock(QuoterValidator.class),bci,vehicles,mock(BciProposalService.class),fdi,mock(EmailAppProvider.class),new QuoterHelper());
 private UserModel user(){var u=new UserModel("",null,new UserDataModel("Victor","Cofre","fixture@example.invalid","","",LocalDate.of(1900,1,1),"Activado",null),new WalletModel(0,0,0,0),null);u.setUserId(new ObjectId());when(users.findByPersonalData_Email("fixture@example.invalid")).thenReturn(Optional.of(u));return u;}
 private SearchPlanRequest request(String alias,String id){return new SearchPlanRequest(id,"TEST12","FIAT","PUNTO","2012",alias,"16.088.150-K","Victor","Cofre","Prueba","fixture@example.invalid","+56912345678","0");}
 @Test void normalManualAndDirectEntryRejectIncompleteProfileBeforeExternalCalls(){user();assertEquals(428,service.searchVehicle(new SearchVehicleRequest("TEST12","16.088.150-K"),"fixture@example.invalid").getStatusCode().value());assertEquals(428,service.searchVehicleBrands("fixture@example.invalid").getStatusCode().value());assertEquals(428,service.searchPlan(request("aseguradora4",""),"fixture@example.invalid").getStatusCode().value());verifyNoInteractions(bci,vehicles,fdi);verify(users,never()).save(any());}
 @Test void eachProviderFailureBecomesItsOwnSafeBusinessResult() throws Exception {var u=user();var p=u.getPersonalData();p.setPhone("+56912345678");p.setDateOfBirth(ProfileRequirements.today().minusYears(40));p.setAddress("Calle 100");p.setStructuredAddress(new ProfileAddress("15","13","Metropolitana","Santiago","13126","Quinta Normal","131","Santiago","Calle",100));var q=new QuoterHelper().createQuoteStructure(new QuoterOwnerModel("16.088.150-K","Victor","Cofre","Prueba"),new QuoterCarModel("TEST12","FIAT","PUNTO","2012","","GRIS","MOTOR","CHASIS",""),new QuoterPurchaserModel("16.088.150-K","Victor","Cofre","Prueba","fixture@example.invalid","+56912345678","0"),"Iniciando",LocalDateTime.now());u.addQuoter(q);when(insurers.findByAlias(anyString())).thenAnswer(i->Optional.of(new InsurerModel(new ObjectId(),i.getArgument(0),i.getArgument(0))));when(fdi.quoteVehicle(any(),any())).thenThrow(new IllegalStateException("private provider secret"));when(bci.findBrandAndModelId(any(),any(),any(),any())).thenThrow(new IllegalStateException("private provider secret"));for(String alias:List.of("aseguradora4","aseguradora5")){var response=service.searchPlan(request(alias,q.getQuoterId()),"fixture@example.invalid");assertEquals(200,response.getStatusCode().value());var data=new ObjectMapper().findAndRegisterModules().valueToTree(response.getBody());assertEquals("PROVIDER_UNAVAILABLE",data.at("/data/error").asText());assertFalse(data.toString().contains("private provider secret"));}assertEquals("Cotizando",q.getQuoterStatus());}
}
