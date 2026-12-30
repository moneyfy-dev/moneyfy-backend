package com.referidos.app.segurosref.services;
import static org.junit.jupiter.api.Assertions.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
class FdiTerritoryServiceTest {
 private HttpServer server;private FdiTerritoryService service;private final List<String> calls=new ArrayList<>();private boolean fail;
 @BeforeEach void setup()throws Exception{
  var json=new ObjectMapper();server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/territories",x->{calls.add(x.getRequestURI().toString());assertEquals("fixture-key",x.getRequestHeaders().getFirst("Authorization"));String path=x.getRequestURI().getPath();Object response;
   if(path.endsWith("/regions"))response=Map.of("total",2,"regions",List.of(Map.of("id","13","region","Metropolitana","countryId",1),Map.of("id","08","region","Biobio","countryId",1)));
   else {boolean second=x.getRequestURI().getQuery().contains("offset=30");boolean south=path.contains("/08/");var rows=new ArrayList<Map<String,String>>();if(south)rows.add(Map.of("id","08102","commune","Coronel","regionId","08","provinceId","081","province","Concepcion"));else for(int i=second?31:1;i<=(second?32:30);i++)rows.add(Map.of("id",String.valueOf(13100+i),"commune","Comuna "+i,"regionId","13","provinceId","131","province","Santiago"));response=Map.of("total",south?1:32,"communes",rows);}
   byte[] data=json.writeValueAsBytes(response);x.getResponseHeaders().set("Content-Type","application/json");x.sendResponseHeaders(fail?503:200,data.length);try(var out=x.getResponseBody()){out.write(data);}
  });server.start();service=new FdiTerritoryService("http://127.0.0.1:"+server.getAddress().getPort(),"fixture-key","1.0","15");
 }
 @AfterEach void close(){server.stop(0);}
 @Test void consumesEveryPageAndCachesOnlyCanonicalProviderIdentifiers(){assertEquals(32,service.communes("13").size());assertTrue(calls.stream().anyMatch(p->p.contains("offset=30")));int n=calls.size();service.communes("13");assertEquals(n,calls.size());var a=service.address("13","13126","Santiago","Carrascal",4929);assertEquals("15",a.countryCode());assertEquals("131",a.provinceCode());assertEquals("13126",a.toFdiAddress().communeCode());assertEquals(4929,a.toFdiAddress().building());}
 @Test void preservesLeadingZerosAndRejectsCrossRegionOrUnknownCommune(){assertEquals("08",service.address("08","08102","Coronel","Calle",100).regionCode());assertThrows(IllegalArgumentException.class,()->service.address("08","13101","Santiago","Calle",100));assertThrows(IllegalArgumentException.class,()->service.communes("13/../"));}
 @Test void providerFailureDoesNotBecomeAnEmptyOrInventedCatalog(){fail=true;assertThrows(RuntimeException.class,()->service.regions());fail=false;assertEquals(2,service.regions().size());}
}
