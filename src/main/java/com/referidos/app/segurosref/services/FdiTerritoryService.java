package com.referidos.app.segurosref.services;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.referidos.app.segurosref.models.ProfileAddress;
@Service
public class FdiTerritoryService {
    public record Region(String id,String name,String countryCode) {}
    public record Commune(String id,String name,String regionCode,String provinceCode,String province) {}
    private record Cached<T>(List<T> rows,long until) {}
    private final RestClient client;
    private final String countryCode;
    private volatile Cached<Region> regionCache;
    private final Map<String,Cached<Commune>> communeCache=new ConcurrentHashMap<>();
    public FdiTerritoryService(@Value("${fdi.qa.base-url}") String base,
            @Value("${fdi.qa.api-key}") String key,@Value("${fdi.qa.version}") String version,
            @Value("${fdi.qa.address-country-code:15}") String countryCode) {
        this.countryCode=countryCode;
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(3000);factory.setReadTimeout(10000);
        client=RestClient.builder().baseUrl(base.replaceAll("/+$","")+"/territories")
            .defaultHeader(HttpHeaders.AUTHORIZATION,key).defaultHeader("x-api-version",version).requestFactory(factory).build();
    }
    private List<JsonNode> pages(String path,String field) {
        var result=new ArrayList<JsonNode>();
        for(int offset=0;offset<600;offset+=30) {
            JsonNode body=client.get().uri(path+"?limit=30&offset="+offset).retrieve().body(JsonNode.class);
            if(body==null||!body.path(field).isArray()||!body.path("total").canConvertToInt())throw new IllegalStateException("Territory unavailable");
            var rows=body.path(field);rows.forEach(result::add);
            if(result.size()>=body.path("total").asInt())return result;
            if(rows.isEmpty())throw new IllegalStateException("Incomplete territory catalog");
        }
        throw new IllegalStateException("Territory pagination limit");
    }
    public synchronized List<Region> regions() {
        long now=System.currentTimeMillis();if(regionCache!=null&&regionCache.until()>now)return regionCache.rows();
        var rows=pages("/regions","regions").stream().map(r -> new Region(r.path("id").asText(),r.path("region").asText(),countryCode))
            .filter(r -> r.id().matches("[0-9]{2}")&&!r.name().isBlank()).toList();
        if(rows.isEmpty())throw new IllegalStateException("Territory unavailable");
        regionCache=new Cached<>(List.copyOf(rows),now+900000);return regionCache.rows();
    }
    public synchronized List<Commune> communes(String region) {
        if(region==null||!region.matches("[0-9]{2}")||regions().stream().noneMatch(r->r.id().equals(region)))throw new IllegalArgumentException("Selecciona una region valida");
        long now=System.currentTimeMillis();var cached=communeCache.get(region);if(cached!=null&&cached.until()>now)return cached.rows();
        var rows=pages("/regions/"+region+"/communes","communes").stream().map(r -> new Commune(r.path("id").asText(),r.path("commune").asText(),r.path("regionId").asText(),r.path("provinceId").asText(),r.path("province").asText()))
            .filter(r->r.id().matches("[0-9]{5}")&&r.regionCode().equals(region)&&!r.name().isBlank()).toList();
        if(rows.isEmpty())throw new IllegalStateException("Territory unavailable");
        communeCache.put(region,new Cached<>(List.copyOf(rows),now+900000));return rows;
    }
    public ProfileAddress address(String regionCode,String communeCode,String city,String street,Integer building) {
        var region=regions().stream().filter(r->r.id().equals(regionCode)).findFirst().orElseThrow(()->new IllegalArgumentException("Selecciona una region valida"));
        var commune=communes(regionCode).stream().filter(c->c.id().equals(communeCode)).findFirst().orElseThrow(()->new IllegalArgumentException("La comuna no pertenece a la region seleccionada"));
        if(city==null||city.isBlank()||city.length()>80||street==null||street.isBlank()||street.length()>100||building==null||building<1)throw new IllegalArgumentException("Completa ciudad, calle y numero del domicilio");
        return new ProfileAddress(countryCode,region.id(),region.name(),city.strip(),commune.id(),commune.name(),commune.provinceCode(),commune.province(),street.strip(),building);
    }
}
