package com.gihansa.controller;

import java.time.Instant;
import java.util.*;
import com.gihansa.gateway.kubernetes.GatewayApiConfiguration;
import com.gihansa.gateway.kubernetes.GatewayApiConfiguration.*;
import com.gihansa.gateway.model.*;
import com.gihansa.kubernetes.Resources;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Pure translation: inputs are a synchronized resource cache, output contains no cluster writes. */
@Component
public final class GatewayTranslator {
    private final ObjectMapper json;
    public GatewayTranslator(ObjectMapper json) { this.json = json; }
    public record Condition(String type, boolean value, String reason, String message) {}
    public record RouteStatus(JsonNode route, JsonNode parent, List<Condition> conditions) {}
    public record Result(GatewayApiConfiguration configuration, List<RouteStatus> routes,
                         Map<String, List<Condition>> listeners, Map<String, JsonNode> certificates) {}

    public Result translate(JsonNode gateway, Map<String, List<JsonNode>> cache) {
        List<Listener> listeners = new ArrayList<>();
        Map<String, List<Condition>> listenerStatus = new LinkedHashMap<>();
        Map<String, JsonNode> certificates = new LinkedHashMap<>();
        List<Rule> rules = new ArrayList<>();
        List<RouteStatus> statuses = new ArrayList<>();
        String ns = Resources.namespace(gateway);
        for (JsonNode listener : gateway.path("spec").path("listeners")) {
            String name = listener.path("name").asText();
            String protocol = listener.path("protocol").asText();
            List<Condition> conditions = new ArrayList<>();
            String certDirectory = null;
            if (!Set.of("HTTP", "HTTPS").contains(protocol)) {
                conditions.add(new Condition("Accepted", false, "UnsupportedProtocol", "Only HTTP and HTTPS are supported"));
            } else if ("HTTPS".equals(protocol)) {
                JsonNode tls = listener.path("tls"), refs = tls.path("certificateRefs");
                JsonNode ref = refs.path(0);
                String certNs = ref.path("namespace").asText(ns);
                JsonNode secret = find(cache, "Secret", certNs, ref.path("name").asText());
                if (!"Terminate".equals(tls.path("mode").asText("Terminate")) || refs.size() != 1
                        || !ref.path("group").asText("").isEmpty() || !"Secret".equals(ref.path("kind").asText("Secret"))
                        || !permitted(cache, "Gateway", ns, "Secret", certNs, ref.path("name").asText())
                        || secret == null || !validCertificate(secret)) {
                    conditions.add(new Condition("ResolvedRefs", false,
                            !permitted(cache, "Gateway", ns, "Secret", certNs, ref.path("name").asText()) ? "RefNotPermitted" : "InvalidCertificateRef",
                            "A valid permitted TLS Secret is required"));
                } else {
                    certificates.put(name, secret); certDirectory = "/var/run/gateway-certs/" + name;
                }
            }
            if (conditions.isEmpty()) {
                conditions.add(new Condition("Accepted", true, "Accepted", "Listener accepted"));
                conditions.add(new Condition("ResolvedRefs", true, "ResolvedRefs", "References resolved"));
                int port = listener.path("port").asInt();
                // Preserve ordinary unprivileged ports; reserve 8080/8443 for standard Service ports.
                int internal = port == 80 ? 8080 : port == 443 ? 8443 : port;
                if (internal < 1024 || internal == 9091) {
                    conditions.clear(); conditions.add(new Condition("Accepted", false, "PortUnavailable", "Unsupported listener port"));
                } else listeners.add(new Listener(name, port, internal, listener.path("hostname").asText(null), protocol, certDirectory));
            }
            JsonNode allowedKinds = listener.at("/allowedRoutes/kinds");
            if (allowedKinds.isArray() && list(allowedKinds).stream().anyMatch(k ->
                    !"HTTPRoute".equals(k.path("kind").asText()) || !"gateway.networking.k8s.io".equals(k.path("group").asText("gateway.networking.k8s.io")))) {
                conditions.removeIf(c -> c.type().equals("ResolvedRefs"));
                conditions.add(new Condition("ResolvedRefs", false, "InvalidRouteKinds", "Some allowed route kinds are unsupported"));
            }
            listenerStatus.put(name, conditions);
        }
        for (JsonNode route : cache.getOrDefault("HTTPRoute", List.of())) {
            String routeNs = Resources.namespace(route);
            for (JsonNode parent : route.path("spec").path("parentRefs")) {
                if (!"Gateway".equals(parent.path("kind").asText("Gateway"))
                        || !"gateway.networking.k8s.io".equals(parent.path("group").asText("gateway.networking.k8s.io"))
                        || !Resources.name(gateway).equals(parent.path("name").asText())
                        || !ns.equals(parent.path("namespace").asText(routeNs))) continue;
                List<Condition> conditions = new ArrayList<>();
                List<Listener> attached = listeners.stream().filter(l ->
                        (!parent.has("sectionName") || parent.path("sectionName").asText().equals(l.name()))
                        && (!parent.has("port") || parent.path("port").asInt() == l.port())
                        && allowed(gateway, l.name(), routeNs, cache)
                        && intersects(l.hostname(), route.path("spec").path("hostnames"))).toList();
                if (attached.isEmpty()) {
                    var selected = listeners.stream().filter(l -> (!parent.has("sectionName") || parent.path("sectionName").asText().equals(l.name()))
                            && (!parent.has("port") || parent.path("port").asInt() == l.port())).toList();
                    String reason = selected.isEmpty() ? "NoMatchingParent" : selected.stream().noneMatch(l -> allowed(gateway,l.name(),routeNs,cache))
                            ? "NotAllowedByListeners" : "NoMatchingListenerHostname";
                    conditions.add(new Condition("Accepted", false, reason, "No permitted compatible listener"));
                    conditions.add(referenceCondition(route, cache));
                } else {
                    conditions.add(new Condition("Accepted", true, "Accepted", "Route accepted"));
                    conditions.add(new Condition("ResolvedRefs", true, "ResolvedRefs", "References resolved"));
                    int index = 0;
                    for (JsonNode rule : route.path("spec").path("rules")) {
                        List<JsonNode> filters = list(rule.path("filters"));
                        boolean unsupported = filters.stream().anyMatch(f -> !Set.of("RequestHeaderModifier",
                                "ResponseHeaderModifier", "RequestRedirect", "URLRewrite").contains(f.path("type").asText()));
                        boolean incompatible = filters.stream().anyMatch(f -> f.has("requestRedirect"))
                                && filters.stream().anyMatch(f -> f.has("urlRewrite"));
                        if (unsupported || incompatible) {
                            conditions.set(0, new Condition("Accepted", false, unsupported ? "UnsupportedValue" : "IncompatibleFilters",
                                    "Unsupported filter combination")); index++; continue;
                        }
                        List<Backend> backends = new ArrayList<>();
                        int backendIndex = 0;
                        for (JsonNode backend : rule.path("backendRefs")) {
                            int weight = backend.path("weight").asInt(1);
                            if (weight == 0) { backendIndex++; continue; }
                            String backendNs = backend.path("namespace").asText(routeNs);
                            String backendName = backend.path("name").asText();
                            JsonNode svc = find(cache, "Service", backendNs, backendName);
                            boolean grant = permitted(cache, "HTTPRoute", routeNs, "Service", backendNs, backendName);
                            boolean kind = backend.path("group").asText("").isEmpty()
                                    && "Service".equals(backend.path("kind").asText("Service"));
                            int port = backend.path("port").asInt();
                            boolean valid = kind && grant && svc != null
                                    && !"ExternalName".equals(svc.path("spec").path("type").asText())
                                    && list(svc.path("spec").path("ports")).stream().anyMatch(p -> p.path("port").asInt() == port);
                            int error = valid ? hasEndpoints(cache, backendNs, backendName) ? 0 : 503 : 500;
                            if (!valid) conditions.set(1, new Condition("ResolvedRefs", false,
                                    !kind ? "InvalidKind" : !grant ? "RefNotPermitted" : "BackendNotFound", "Invalid Service backend reference"));
                            int connectionPort = valid ? connectionPort(svc,port,cache) : port;
                            if (valid && connectionPort == 0) error = 503;
                            String uri = valid ? "http://" + backendName + "." + backendNs + ".svc.cluster.local:" + (connectionPort == 0 ? port : connectionPort)
                                    : "http://invalid.invalid";
                            backends.add(new Backend("backend-" + backendIndex++, uri, weight, error));
                        }
                        Policy policy = policy(gateway, route, cache);
                        List<JsonNode> matches = list(rule.path("matches"));
                        if (matches.isEmpty()) matches = List.of(json.createObjectNode());
                        int matchIndex = 0;
                        for (JsonNode match : matches) {
                            String type = match.path("path").path("type").asText("PathPrefix");
                            boolean invalidMatch = !Set.of("PathPrefix", "Exact").contains(type)
                                    || list(match.path("headers")).stream().anyMatch(h -> !"Exact".equals(h.path("type").asText("Exact")))
                                    || list(match.path("queryParams")).stream().anyMatch(h -> !"Exact".equals(h.path("type").asText("Exact")));
                            if (invalidMatch) {
                                conditions.set(0, new Condition("Accepted", false, "UnsupportedValue", "Only exact header/query and exact/prefix paths supported"));
                                continue;
                            }
                            for (Listener l : attached) {
                                String id = Resources.uid(route) + "/" + index + "/" + matchIndex + "/" + l.name();
                                rules.add(new Rule(id, l.name(), list(route.path("spec").path("hostnames")).stream().map(JsonNode::asText).toList(),
                                        type, match.path("path").path("value").asText("/"), match.path("method").asText(null),
                                        matches(match.path("headers"), true), matches(match.path("queryParams"), false),
                                        Instant.parse(route.path("metadata").path("creationTimestamp").asText("1970-01-01T00:00:00Z")),
                                        routeNs + "/" + Resources.name(route), index, backends, filters, policy.auth, policy.traffic, policy.blocked));
                            }
                            matchIndex++;
                        }
                        index++;
                    }
                }
                statuses.add(new RouteStatus(route, parent, conditions));
            }
        }
        return new Result(new GatewayApiConfiguration(Resources.uid(gateway), listeners, rules), statuses, listenerStatus, certificates);
    }

    private record Policy(AuthenticationPolicy auth, List<NamedTrafficPolicy> traffic, boolean blocked) {}
    long attachedRouteCount(JsonNode gateway, JsonNode listener, Map<String,List<JsonNode>> cache) {
        String ns=Resources.namespace(gateway), name=Resources.name(gateway);
        return cache.getOrDefault("HTTPRoute",List.of()).stream().filter(route -> {
            String routeNs=Resources.namespace(route);
            return allowed(gateway,listener.path("name").asText(),routeNs,cache)
                    && intersects(listener.path("hostname").asText(null),route.at("/spec/hostnames"))
                    && list(route.at("/spec/parentRefs")).stream().anyMatch(p ->
                    "Gateway".equals(p.path("kind").asText("Gateway")) && "gateway.networking.k8s.io".equals(p.path("group").asText("gateway.networking.k8s.io"))
                    && name.equals(p.path("name").asText()) && ns.equals(p.path("namespace").asText(routeNs))
                    && (!p.has("sectionName") || listener.path("name").asText().equals(p.path("sectionName").asText()))
                    && (!p.has("port") || listener.path("port").asInt() == p.path("port").asInt()));
        }).count();
    }
    private Condition referenceCondition(JsonNode route, Map<String,List<JsonNode>> cache) {
        String ns = Resources.namespace(route);
        for (var rule : route.at("/spec/rules")) for (var backend : rule.path("backendRefs")) {
            String toNs=backend.path("namespace").asText(ns), name=backend.path("name").asText();
            if (!backend.path("group").asText("").isEmpty() || !"Service".equals(backend.path("kind").asText("Service")))
                return new Condition("ResolvedRefs",false,"InvalidKind","Unsupported backend kind");
            if (!permitted(cache,"HTTPRoute",ns,"Service",toNs,name)) return new Condition("ResolvedRefs",false,"RefNotPermitted","Backend reference not permitted");
            var svc=find(cache,"Service",toNs,name);
            if (svc == null || list(svc.at("/spec/ports")).stream().noneMatch(p -> p.path("port").asInt() == backend.path("port").asInt()))
                return new Condition("ResolvedRefs",false,"BackendNotFound","Backend Service or port not found");
        }
        return new Condition("ResolvedRefs",true,"ResolvedRefs","References resolved");
    }
    /** Headless DNS resolves directly to endpoints: there is no Service VIP to translate the port. */
    static int connectionPort(JsonNode service, int servicePort, Map<String,List<JsonNode>> cache) {
        if (!"None".equals(service.at("/spec/clusterIP").asText())) return servicePort;
        var port = list(service.at("/spec/ports")).stream().filter(p -> p.path("port").asInt() == servicePort).findFirst().orElseThrow();
        if (!port.has("targetPort")) return servicePort;
        if (port.path("targetPort").isIntegralNumber()) return port.path("targetPort").asInt();
        var numbers = new HashSet<Integer>();
        for (var slice : cache.getOrDefault("EndpointSlice",List.of()))
            if (Resources.namespace(service).equals(Resources.namespace(slice)) && Resources.name(service).equals(slice.at("/metadata/labels/kubernetes.io~1service-name").asText()))
                for (var endpointPort : slice.path("ports")) if (port.path("name").asText().equals(endpointPort.path("name").asText()) && endpointPort.path("port").asInt() > 0)
                    numbers.add(endpointPort.path("port").asInt());
        // Mixed endpoint ports cannot be represented by one DNS destination. Fail closed, never guess.
        return numbers.size() == 1 ? numbers.iterator().next() : 0;
    }
    List<Condition> policyConditions(JsonNode policy, Map<String,List<JsonNode>> cache) {
        var ref = policy.at("/spec/targetRef");
        String kind = ref.path("kind").asText();
        if (!Set.of("Gateway", "HTTPRoute").contains(kind)
                || !"gateway.networking.k8s.io".equals(ref.path("group").asText("gateway.networking.k8s.io")))
            return List.of(new Condition("Accepted", false, "InvalidTarget", "Expected a same-namespace Gateway or HTTPRoute"));
        var target = find(cache,kind,Resources.namespace(policy),ref.path("name").asText());
        if (target == null) return List.of(new Condition("Accepted", false, "TargetNotFound", "Policy target does not exist"));
        boolean conflict = cache.getOrDefault("MiniGatewayPolicy",List.of()).stream().filter(p ->
                Resources.namespace(p).equals(Resources.namespace(policy)) && p.at("/spec/targetRef/kind").asText().equals(kind)
                        && p.at("/spec/targetRef/name").asText().equals(ref.path("name").asText())).count() > 1;
        boolean valid = !policy(target,target,cache).blocked();
        return List.of(new Condition("Accepted", valid, valid ? "Accepted" : conflict ? "Conflicted" : "Invalid",
                valid ? "Policy validated" : "Protected traffic is blocked until this policy is corrected"));
    }
    private Policy policy(JsonNode gateway, JsonNode route, Map<String, List<JsonNode>> cache) {
        AuthenticationPolicy auth = AuthenticationPolicy.PUBLIC;
        List<NamedTrafficPolicy> traffic = new ArrayList<>();
        boolean blocked = false;
        for (JsonNode target : List.of(gateway, route)) {
            List<JsonNode> attached = cache.getOrDefault("MiniGatewayPolicy", List.of()).stream()
                    .filter(p -> Resources.namespace(p).equals(Resources.namespace(target))
                            && p.at("/spec/targetRef/name").asText().equals(Resources.name(target))
                            && p.at("/spec/targetRef/kind").asText().equals(target.path("kind").asText())).toList();
            if (attached.size() > 1) { blocked = true; continue; }
            for (JsonNode p : attached) {
                try {
                    if (p.path("spec").has("authentication")) {
                        if (!p.at("/spec/authentication/mode").isTextual()) throw new IllegalArgumentException("Authentication mode required");
                        auth = json.treeToValue(p.at("/spec/authentication"), AuthenticationPolicy.class);
                    }
                    if (p.path("spec").has("traffic")) {
                        TrafficPolicy value = json.treeToValue(p.at("/spec/traffic"), TrafficPolicy.class);
                        if (value.requests() != null && !value.requests().enabled()) throw new IllegalArgumentException("Invalid bucket");
                        if (value.webSocket() != null && value.webSocket().concurrentConnections() > 0) {
                            var ws = value.webSocket();
                            if (ws.heartbeatInterval() == null || ws.leaseDuration() == null || ws.heartbeatInterval().isNegative()
                                    || ws.heartbeatInterval().isZero() || ws.leaseDuration().compareTo(ws.heartbeatInterval().multipliedBy(2)) < 0
                                    || ws.messages() != null && !ws.messages().enabled() || ws.establishments() != null && !ws.establishments().enabled())
                                throw new IllegalArgumentException("Invalid WebSocket lease/bucket");
                        }
                        traffic.add(new NamedTrafficPolicy(Resources.namespace(p) + "." + Resources.name(p), value));
                    }
                } catch (RuntimeException error) { blocked = true; }
            }
        }
        return new Policy(auth, traffic, blocked);
    }
    static JsonNode find(Map<String, List<JsonNode>> cache, String kind, String ns, String name) {
        return cache.getOrDefault(kind, List.of()).stream().filter(r -> Resources.name(r).equals(name)
                && Resources.namespace(r).equals(ns)).findFirst().orElse(null);
    }
    static boolean permitted(Map<String, List<JsonNode>> cache, String fromKind, String fromNs, String toKind, String toNs, String toName) {
        if (fromNs.equals(toNs)) return true;
        return cache.getOrDefault("ReferenceGrant", List.of()).stream().filter(g -> Resources.namespace(g).equals(toNs))
                .anyMatch(g -> list(g.at("/spec/from")).stream().anyMatch(f ->
                        "gateway.networking.k8s.io".equals(f.path("group").asText()) && fromKind.equals(f.path("kind").asText())
                                && fromNs.equals(f.path("namespace").asText()))
                        && list(g.at("/spec/to")).stream().anyMatch(t -> t.path("group").asText("").isEmpty()
                                && toKind.equals(t.path("kind").asText()) && (!t.has("name") || toName.equals(t.path("name").asText()))));
    }
    private boolean allowed(JsonNode gateway, String listener, String ns, Map<String, List<JsonNode>> cache) {
        JsonNode selected = list(gateway.at("/spec/listeners")).stream().filter(l -> l.path("name").asText().equals(listener)).findFirst().orElseThrow();
        JsonNode allowed = selected.path("allowedRoutes");
        if (allowed.has("kinds") && list(allowed.path("kinds")).stream().noneMatch(k ->
                "HTTPRoute".equals(k.path("kind").asText()) && "gateway.networking.k8s.io".equals(k.path("group").asText("gateway.networking.k8s.io")))) return false;
        String from = allowed.path("namespaces").path("from").asText("Same");
        if ("All".equals(from)) return true;
        if ("Same".equals(from)) return ns.equals(Resources.namespace(gateway));
        JsonNode namespace = cache.getOrDefault("Namespace", List.of()).stream().filter(n -> Resources.name(n).equals(ns)).findFirst().orElse(null);
        if (namespace == null) return false;
        JsonNode selector = allowed.at("/namespaces/selector"), labels = namespace.at("/metadata/labels");
        for (var entry : selector.path("matchLabels").properties())
            if (!entry.getValue().asText().equals(labels.path(entry.getKey()).asText(null))) return false;
        for (JsonNode expression : selector.path("matchExpressions")) {
            String key = expression.path("key").asText(), value = labels.path(key).asText(null);
            boolean contained = list(expression.path("values")).stream().anyMatch(v -> v.asText().equals(value));
            boolean ok = switch (expression.path("operator").asText()) {
                case "In" -> contained; case "NotIn" -> !contained;
                case "Exists" -> labels.has(key); case "DoesNotExist" -> !labels.has(key); default -> false;
            };
            if (!ok) return false;
        }
        return true;
    }
    private boolean hasEndpoints(Map<String, List<JsonNode>> cache, String ns, String service) {
        return cache.getOrDefault("EndpointSlice", List.of()).stream()
                .filter(s -> ns.equals(Resources.namespace(s)) && service.equals(s.at("/metadata/labels/kubernetes.io~1service-name").asText()))
                .flatMap(s -> list(s.path("endpoints")).stream())
                .anyMatch(e -> !e.at("/conditions/terminating").asBoolean(false) && e.at("/conditions/ready").asBoolean(true));
    }
    private boolean validCertificate(JsonNode secret) {
        try {
            byte[] cert = Base64.getDecoder().decode(secret.at("/data/tls.crt").asText());
            var parsed = (java.security.cert.X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(cert));
            parsed.checkValidity();
            byte[] keyBytes = Base64.getDecoder().decode(secret.at("/data/tls.key").asText());
            try (var pem = new org.bouncycastle.openssl.PEMParser(new java.io.StringReader(new String(keyBytes, java.nio.charset.StandardCharsets.US_ASCII)))) {
                Object key = pem.readObject();
                var converter = new org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter();
                java.security.PrivateKey privateKey;
                if (key instanceof org.bouncycastle.openssl.PEMKeyPair pair) privateKey = converter.getKeyPair(pair).getPrivate();
                else if (key instanceof org.bouncycastle.asn1.pkcs.PrivateKeyInfo info) privateKey = converter.getPrivateKey(info);
                else return false; // Encrypted keys and unrelated PEM objects are not supported.
                String algorithm = switch (parsed.getPublicKey().getAlgorithm()) {
                    case "RSA" -> "SHA256withRSA";
                    case "EC" -> "SHA256withECDSA";
                    case "Ed25519", "EdDSA" -> "Ed25519";
                    default -> throw new IllegalArgumentException("Unsupported TLS key algorithm");
                };
                byte[] challenge = "MiniGateway certificate key validation".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                var signature = java.security.Signature.getInstance(algorithm);
                signature.initSign(privateKey); signature.update(challenge); byte[] signed = signature.sign();
                signature.initVerify(parsed.getPublicKey()); signature.update(challenge);
                return signature.verify(signed);
            }
        } catch (Exception e) { return false; }
    }
    private boolean intersects(String listener, JsonNode hosts) {
        if (listener == null || hosts.isEmpty()) return true;
        return list(hosts).stream().anyMatch(h -> hostnameMatches(listener, h.asText()) || hostnameMatches(h.asText(), listener));
    }
    public static boolean hostnameMatches(String pattern, String host) {
        return pattern == null || pattern.equals(host) || (pattern.startsWith("*.") && host.endsWith(pattern.substring(1))
                && host.length() > pattern.length() - 1);
    }
    private Map<String, String> matches(JsonNode values, boolean lowercase) {
        Map<String, String> result = new LinkedHashMap<>();
        for (JsonNode value : values) result.put(lowercase ? value.path("name").asText().toLowerCase(Locale.ROOT) : value.path("name").asText(), value.path("value").asText());
        return result;
    }
    static List<JsonNode> list(JsonNode node) {
        List<JsonNode> result = new ArrayList<>();
        if (node.isArray()) node.forEach(result::add);
        return result;
    }
}
