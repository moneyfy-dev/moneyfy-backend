package com.referidos.app.segurosref.services.impl;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.bson.types.ObjectId;
import org.springframework.mock.env.MockEnvironment;
import com.referidos.app.segurosref.repositories.*;
import com.referidos.app.segurosref.models.*;
import com.referidos.app.segurosref.requests.UserUpdateRequest;
import com.referidos.app.segurosref.validators.UserValidator;
import com.referidos.app.segurosref.helpers.ValidateInputHelper;
import com.referidos.app.segurosref.services.*;
class UserProfileCompletionTest {
 private final UserRepository users=mock(UserRepository.class);private final FdiTerritoryService locations=mock(FdiTerritoryService.class);private UserServiceImpl service;private UserModel user;
 @BeforeEach void setup(){var validator=new UserValidator(new ValidateInputHelper(new MockEnvironment().withProperty("message.field.null","is required")));service=new UserServiceImpl(users,locations,mock(AuthRepository.class),mock(ReferredRepository.class),mock(TransactionRepository.class),mock(PaymentRepository.class),validator,mock(org.springframework.security.crypto.password.PasswordEncoder.class));user=new UserModel("",null,new UserDataModel("Victor","Cofre","fixture@example.invalid","","",LocalDate.of(1900,1,1),"Activado",null),new WalletModel(0,0,0,0),null);user.setUserId(new ObjectId());when(users.findByPersonalData_Email("fixture@example.invalid")).thenReturn(Optional.of(user));when(users.save(any())).thenAnswer(i->i.getArgument(0));when(locations.address("13","13126","Santiago","Carrascal",4929)).thenReturn(new ProfileAddress("15","13","Metropolitana","Santiago","13126","Quinta Normal","131","Santiago","Carrascal",4929));}
 private UserUpdateRequest request(LocalDate birth){return new UserUpdateRequest("Victor","Cofre","+56912345678","",birth.toString(),null,"Carrascal",4929,"13","Santiago","13126");}
 @Test void savesProviderCodesAndCitySeparatelyInMongoDocument(){assertEquals(200,service.update(request(ProfileRequirements.today().minusYears(40)),"fixture@example.invalid").getStatusCode().value());var p=user.getPersonalData();assertEquals("Carrascal 4929",p.getAddress());assertEquals("13126",p.getStructuredAddress().communeCode());assertEquals("Santiago",p.getStructuredAddress().city());assertEquals("15",p.getStructuredAddress().toFdiAddress().countryCode());verify(users).save(user);var conversions=org.springframework.data.mongodb.core.convert.MongoCustomConversions.create(a->{});var mapping=new org.springframework.data.mongodb.core.mapping.MongoMappingContext();mapping.setSimpleTypeHolder(conversions.getSimpleTypeHolder());mapping.afterPropertiesSet();var converter=new org.springframework.data.mongodb.core.convert.MappingMongoConverter(org.springframework.data.mongodb.core.convert.NoOpDbRefResolver.INSTANCE,mapping);converter.setCustomConversions(conversions);converter.afterPropertiesSet();var bson=new org.bson.Document();converter.write(p,bson);assertEquals("13126",bson.get("structuredAddress",org.bson.Document.class).getString("communeCode"));assertEquals(p.getStructuredAddress(),converter.read(UserDataModel.class,bson).getStructuredAddress());}
 @Test void rejectsAges18And90BeforeAnySave(){for(int age:new int[]{18,90})assertEquals(428,service.update(request(ProfileRequirements.today().minusYears(age)),"fixture@example.invalid").getStatusCode().value());verify(users,never()).save(any());verifyNoInteractions(locations);}
 @Test void mismatchedCommuneCannotBeSaved(){when(locations.address(any(),any(),any(),any(),any())).thenThrow(new IllegalArgumentException("La comuna no pertenece a la region"));assertEquals(428,service.update(request(ProfileRequirements.today().minusYears(40)),"fixture@example.invalid").getStatusCode().value());verify(users,never()).save(any());}
 @Test void territoryFailureDoesNotMutateProfile(){when(locations.address(any(),any(),any(),any(),any())).thenThrow(new IllegalStateException("private upstream detail"));assertEquals(503,service.update(request(ProfileRequirements.today().minusYears(40)),"fixture@example.invalid").getStatusCode().value());verify(users,never()).save(any());assertNull(user.getPersonalData().getStructuredAddress());}
}
