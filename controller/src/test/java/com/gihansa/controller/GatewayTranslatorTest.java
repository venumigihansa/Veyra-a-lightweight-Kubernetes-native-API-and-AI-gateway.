package com.gihansa.controller;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class GatewayTranslatorTest {
    final JsonMapper json = JsonMapper.builder().build();
    final GatewayTranslator translator = new GatewayTranslator(json);
    JsonNode read(String value) { return json.readTree(value); }
    JsonNode gateway() { return read("""
        {"apiVersion":"gateway.networking.k8s.io/v1","kind":"Gateway","metadata":{"name":"public","namespace":"edge","uid":"gateway-uid"},
         "spec":{"gatewayClassName":"minigateway","listeners":[{"name":"http","port":80,"protocol":"HTTP","allowedRoutes":{"namespaces":{"from":"All"}}}]}}
        """); }
    JsonNode route(String backend) { return read("""
        {"kind":"HTTPRoute","metadata":{"name":"orders","namespace":"apps","uid":"route-uid"},"spec":{
         "parentRefs":[{"name":"public","namespace":"edge"}],"rules":[{"backendRefs":[%s]}]}}
        """.formatted(backend)); }
    Map<String,List<JsonNode>> cache(JsonNode route) {
        return new HashMap<>(Map.of("HTTPRoute", List.of(route), "Service", List.of(read("""
            {"kind":"Service","metadata":{"name":"orders","namespace":"apps"},"spec":{"ports":[{"port":8080}]}}
            """)), "EndpointSlice", List.of(read("""
            {"metadata":{"namespace":"apps","labels":{"kubernetes.io/service-name":"orders"}},"endpoints":[{"conditions":{"ready":true},"addresses":["10.0.0.4"]}]}
            """))));
    }
    @Test void resolvesServiceDnsAndPreservesPathByDefault() {
        var result = translator.translate(gateway(), cache(route("{\"name\":\"orders\",\"port\":8080}")));
        var rule = result.configuration().rules().getFirst();
        assertThat(rule.path()).isEqualTo("/");
        assertThat(rule.backends().getFirst().uri()).isEqualTo("http://orders.apps.svc.cluster.local:8080");
        assertThat(rule.backends().getFirst().errorStatus()).isZero();
        assertThat(rule.authentication().mode().name()).isEqualTo("PUBLIC");
    }
    @Test void invalidWeightedBackendIsRetained() {
        var result = translator.translate(gateway(), cache(route("{\"name\":\"missing\",\"port\":8080,\"weight\":3},{\"name\":\"orders\",\"port\":8080,\"weight\":1}")));
        var backends = result.configuration().rules().getFirst().backends();
        assertThat(backends).hasSize(2);
        assertThat(backends.getFirst().errorStatus()).isEqualTo(500);
        assertThat(backends.getFirst().weight()).isEqualTo(3);
        assertThat(result.routes().getFirst().conditions()).anyMatch(c -> c.type().equals("ResolvedRefs") && !c.value());
    }
    @Test void readyEndpointLossProduces503NotInvalidReference() {
        var state = cache(route("{\"name\":\"orders\",\"port\":8080}")); state.put("EndpointSlice", List.of());
        var result = translator.translate(gateway(), state);
        assertThat(result.configuration().rules().getFirst().backends().getFirst().errorStatus()).isEqualTo(503);
        assertThat(result.routes().getFirst().conditions()).allMatch(GatewayTranslator.Condition::value);
    }
    @Test void crossNamespaceRequiresGrantAndRevocationRemovesAccess() {
        var state = cache(route("{\"name\":\"orders\",\"namespace\":\"other\",\"port\":8080}"));
        state.put("Service", List.of(read("{\"metadata\":{\"namespace\":\"other\",\"name\":\"orders\"},\"spec\":{\"ports\":[{\"port\":8080}]}}")));
        assertThat(translator.translate(gateway(), state).configuration().rules().getFirst().backends().getFirst().errorStatus()).isEqualTo(500);
        state.put("ReferenceGrant", List.of(read("""
          {"metadata":{"namespace":"other"},"spec":{"from":[{"group":"gateway.networking.k8s.io","kind":"HTTPRoute","namespace":"apps"}],"to":[{"group":"","kind":"Service","name":"orders"}]}}
          """)));
        assertThat(translator.translate(gateway(), state).configuration().rules().getFirst().backends().getFirst().errorStatus()).isEqualTo(503);
        state.put("ReferenceGrant", List.of());
        assertThat(translator.translate(gateway(), state).configuration().rules().getFirst().backends().getFirst().errorStatus()).isEqualTo(500);
    }
    @Test void observedRouteDeletionCompilesEmptyConfiguration() {
        var result = translator.translate(gateway(), Map.of());
        assertThat(new com.gihansa.gateway.kubernetes.GatewayApiCompiler().compile(result.configuration()).routes()).isEmpty();
    }
    @Test void duplicatePolicyFailsClosed() {
        var state = cache(route("{\"name\":\"orders\",\"port\":8080}"));
        JsonNode policy = read("""
          {"metadata":{"name":"p","namespace":"apps"},"spec":{"targetRef":{"kind":"HTTPRoute","name":"orders"},"authentication":{"mode":"JWT"}}}
          """);
        state.put("MiniGatewayPolicy", List.of(policy, policy));
        assertThat(translator.translate(gateway(), state).configuration().rules().getFirst().blocked()).isTrue();
    }
    @Test void namespaceAttachmentDefaultsToSameNamespace() {
        JsonNode local = gateway().deepCopy(); ((tools.jackson.databind.node.ObjectNode)local.at("/spec/listeners/0")).remove("allowedRoutes");
        var result = translator.translate(local, cache(route("{\"name\":\"orders\",\"port\":8080}")));
        assertThat(result.configuration().rules()).isEmpty();
        assertThat(result.routes().getFirst().conditions().getFirst().value()).isFalse();
        assertThat(result.routes().getFirst().conditions()).anyMatch(c -> c.type().equals("ResolvedRefs") && c.value());
    }
    @Test void headlessServiceConnectsToEndpointPortNotVirtualServicePort() {
        var service=read("""
          {"metadata":{"name":"orders","namespace":"apps"},"spec":{"clusterIP":"None","ports":[{"name":"http","port":8080,"targetPort":3000}]}}
          """);
        assertThat(GatewayTranslator.connectionPort(service,8080,Map.of())).isEqualTo(3000);
        ((tools.jackson.databind.node.ObjectNode)service.at("/spec/ports/0")).put("targetPort","http");
        var slice=read("""
          {"metadata":{"namespace":"apps","labels":{"kubernetes.io/service-name":"orders"}},"ports":[{"name":"http","port":3000}]}
          """);
        assertThat(GatewayTranslator.connectionPort(service,8080,Map.of("EndpointSlice",List.of(slice)))).isEqualTo(3000);
        assertThat(GatewayTranslator.connectionPort(service,8080,Map.of())).isZero();
    }
    @Test void unresolvedTlsDoesNotEraseLogicalRouteAttachmentCount() {
        var gw=gateway(); var listener=(tools.jackson.databind.node.ObjectNode)gw.at("/spec/listeners/0");
        listener.put("protocol","HTTPS").put("port",443);
        var state=cache(route("{\"name\":\"orders\",\"port\":8080}"));
        assertThat(translator.translate(gw,state).configuration().listeners()).isEmpty();
        assertThat(translator.attachedRouteCount(gw,listener,state)).isEqualTo(1);
    }
}
