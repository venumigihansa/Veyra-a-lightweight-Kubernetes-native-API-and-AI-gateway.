package com.gihansa.gateway.routing;

import com.gihansa.gateway.kubernetes.*;
import com.gihansa.gateway.model.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class GatewayApiRoutingTest {
    GatewayApiConfiguration.Rule rule(String id, String type, String path, String host, Map<String,String> headers) {
        return new GatewayApiConfiguration.Rule(id,"http",host==null?List.of():List.of(host),type,path,null,headers,Map.of(),Instant.EPOCH,id,0,
                List.of(new GatewayApiConfiguration.Backend("one","http://orders.apps.svc.cluster.local:8080",1,0)),List.of(),AuthenticationPolicy.PUBLIC,List.of(),false);
    }
    GatewayConfigurationSnapshot snapshot(GatewayApiConfiguration.Rule... rules) {
        return new GatewayApiCompiler().compile(new GatewayApiConfiguration("uid",List.of(new GatewayApiConfiguration.Listener("http",80,8080,null,"HTTP",null)),List.of(rules)));
    }
    GatewayRequestContext request(String path) { return new GatewayRequestContext(GatewayProtocol.HTTP,HttpMethod.GET,"api.example.com",8080,path,"a=%2F",Map.of("x-mode","canary"),Map.of("a","/")); }
    String resolve(GatewayConfigurationSnapshot s, String path) { return new DefaultRouteResolver().resolve(request(path), s.listenersById().get("http"),s).map(r->r.route().id()).orElse("none"); }
    @Test void exactAndHeaderSpecificityAndSegmentBoundaries() {
        var s=snapshot(rule("prefix","PathPrefix","/orders",null,Map.of()),rule("exact","Exact","/orders",null,Map.of()),rule("headers","Exact","/orders",null,Map.of("x-mode","canary")));
        assertThat(resolve(s,"/orders")).isEqualTo("headers");
        assertThat(resolve(s,"/orders/1")).isEqualTo("prefix");
        assertThat(resolve(s,"/orders-other")).isEqualTo("none");
    }
    @Test void hostnameSpecificityPrecedesPathSpecificity() {
        var s=snapshot(rule("wildcard","Exact","/orders","*.example.com",Map.of()),rule("host","PathPrefix","/","api.example.com",Map.of()));
        assertThat(resolve(s,"/orders")).isEqualTo("host");
    }
    @Test void serviceDnsAuthorityAndOriginalPathQueryRemainFixed() {
        var s=snapshot(rule("route","PathPrefix","/",null,Map.of()));
        var target=s.targetsByUpstreamId().get("route").getFirst();
        assertThat(new UpstreamUriResolver().resolve(s.routes().getFirst(),target,request("//attacker.example/orders")).toString())
                .isEqualTo("http://orders.apps.svc.cluster.local:8080//attacker.example/orders?a=%2F");
    }
    @Test void invalidBackendsKeepTheirWeight() {
        var base=rule("route","PathPrefix","/",null,Map.of());
        var weighted=new GatewayApiConfiguration.Rule(base.id(),base.listener(),base.hostnames(),base.pathType(),base.path(),null,Map.of(),Map.of(),Instant.EPOCH,"route",0,
                List.of(new GatewayApiConfiguration.Backend("invalid","http://invalid.invalid",3,500),new GatewayApiConfiguration.Backend("valid","http://orders:8080",1,0)),List.of(),AuthenticationPolicy.PUBLIC,List.of(),false);
        var s=snapshot(weighted);var match=new DefaultRouteResolver().resolve(request("/"),s.listenersById().get("http"),s).orElseThrow();
        var selector=new WeightedRoundRobinTargetSelector();int errors=0;
        for(int i=0;i<40;i++) if(selector.select(match).errorStatus()==500) errors++;
        assertThat(errors).isEqualTo(30);
    }
}
