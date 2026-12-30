package com.referidos.app.segurosref.models;
import com.referidos.app.segurosref.integrations.fdi.requests.FDIDealUpAddressRequest;
/** FID Deal country codes and Territory identifiers are distinct namespaces. */
public record ProfileAddress(String countryCode, String regionCode, String region, String city,
        String communeCode, String commune, String provinceCode, String province,
        String streetName, Integer building) {
    public FDIDealUpAddressRequest toFdiAddress() {
        return new FDIDealUpAddressRequest(streetName, building, countryCode, regionCode, communeCode);
    }
}
