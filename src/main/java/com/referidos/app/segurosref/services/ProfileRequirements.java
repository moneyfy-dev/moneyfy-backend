package com.referidos.app.segurosref.services;
import java.time.*;
import java.util.*;
import com.referidos.app.segurosref.models.UserDataModel;
public final class ProfileRequirements {
    private ProfileRequirements() {}
    public static LocalDate today() { return LocalDate.now(ZoneId.of("America/Santiago")); }
    public static boolean validBirthDate(LocalDate birth, LocalDate today) {
        if (birth == null || birth.isAfter(today)) return false;
        int age=Period.between(birth,today).getYears();return age>18 && age<90;
    }
    public static boolean validPhone(String value) {
        if (value==null)return false;String digits=value.replaceAll("[ +()\\-]", "");
        return digits.matches("9[0-9]{8}|569[0-9]{8}");
    }
    public static List<String> missing(UserDataModel p) {
        var out=new ArrayList<String>();
        if(p==null)return List.of("personalData");
        if(blank(p.getName()))out.add("name");if(blank(p.getSurname()))out.add("surname");
        if(blank(p.getEmail())||!p.getEmail().contains("@"))out.add("email");
        if(!validPhone(p.getPhone()))out.add("phone");if(blank(p.getAddress()))out.add("address");
        if(!validBirthDate(p.getDateOfBirth(),today()))out.add("dateOfBirth");
        var a=p.getStructuredAddress();
        if(a==null)out.add("structuredAddress");
        else {
            if(blank(a.countryCode()))out.add("countryCode");if(blank(a.regionCode()))out.add("regionCode");
            if(blank(a.city()))out.add("city");if(blank(a.communeCode()))out.add("communeCode");
            if(blank(a.streetName()))out.add("streetName");if(a.building()==null||a.building()<1)out.add("building");
        }
        return List.copyOf(out);
    }
    public static boolean blank(String value){return value==null||value.isBlank();}
}
