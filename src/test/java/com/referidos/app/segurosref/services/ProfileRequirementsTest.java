package com.referidos.app.segurosref.services;
import static org.junit.jupiter.api.Assertions.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import com.referidos.app.segurosref.models.*;
class ProfileRequirementsTest {
 private final LocalDate today=LocalDate.of(2026,12,30);
 @Test void strictCompletedAgeBoundaries(){assertFalse(ProfileRequirements.validBirthDate(today.minusYears(18),today));assertFalse(ProfileRequirements.validBirthDate(today.minusYears(19).plusDays(1),today));assertTrue(ProfileRequirements.validBirthDate(today.minusYears(19),today));assertTrue(ProfileRequirements.validBirthDate(today.minusYears(90).plusDays(1),today));assertFalse(ProfileRequirements.validBirthDate(today.minusYears(90),today));assertFalse(ProfileRequirements.validBirthDate(today.plusDays(1),today));assertFalse(ProfileRequirements.validBirthDate(null,today));}
 @Test void incompleteLegacyProfilesCannotQuote(){var p=new UserDataModel("Victor","Cofre","fixture@example.invalid","","",LocalDate.of(1900,1,1),"Activado",null);assertTrue(ProfileRequirements.missing(p).containsAll(java.util.List.of("phone","address","dateOfBirth","structuredAddress")));}
 @Test void completeProfileAndChileanPhoneVariants(){var p=new UserDataModel("Victor","Cofre","fixture@example.invalid","+56912345678","Calle 100",ProfileRequirements.today().minusYears(40),"Activado",null);p.setStructuredAddress(new ProfileAddress("15","13","Metropolitana","Santiago","13126","Quinta Normal","131","Santiago","Calle",100));assertTrue(ProfileRequirements.missing(p).isEmpty());assertTrue(ProfileRequirements.validPhone("912345678"));assertFalse(ProfileRequirements.validPhone("123"));}
}
