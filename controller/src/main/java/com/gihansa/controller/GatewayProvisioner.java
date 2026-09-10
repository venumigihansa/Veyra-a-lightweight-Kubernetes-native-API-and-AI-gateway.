package com.gihansa.controller;

import com.gihansa.gateway.kubernetes.GatewayApiConfiguration;
import com.gihansa.kubernetes.Resources;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import java.util.*;

/** Only resources owned by the exact Gateway UID may be updated. Customer Services are read-only. */
@Component
public final class GatewayProvisioner {
    private final Resources resources;
    private final ObjectMapper json;
    private final ControllerProperties properties;
    private final ControllerLeadership leadership;
    public GatewayProvisioner(Resources resources, ObjectMapper json, ControllerProperties properties, ControllerLeadership leadership) {
        this.resources = resources; this.json = json; this.properties = properties; this.leadership = leadership;
    }
    public static String name(JsonNode gateway) { return "mg-" + Resources.uid(gateway); }
    private ObjectNode object(JsonNode gateway, String kind, String name) {
        ObjectNode value = json.createObjectNode().put("apiVersion", Resources.api(kind)).put("kind", kind);
        var meta = value.putObject("metadata").put("namespace", Resources.namespace(gateway)).put("name", name);
        meta.putObject("labels").put(Resources.OWNER, Resources.uid(gateway)).put("app.kubernetes.io/component", "proxy");
        meta.putArray("ownerReferences").addObject().put("apiVersion", Resources.API).put("kind", "Gateway")
                .put("name", Resources.name(gateway)).put("uid", Resources.uid(gateway)).put("controller", true).put("blockOwnerDeletion", true);
        return value;
    }
    private void apply(JsonNode gateway, ObjectNode value) {
        if (!leadership.renew()) throw new IllegalStateException("Leadership lost");
        JsonNode old = resources.get(value.path("kind").asText(), Resources.namespace(gateway), Resources.name(value));
        if (old != null && GatewayTranslator.list(old.at("/metadata/ownerReferences")).stream().noneMatch(o ->
                Resources.uid(gateway).equals(o.path("uid").asText()) && o.path("controller").asBoolean()))
            throw new IllegalStateException("Refusing to adopt unrelated " + value.path("kind").asText());
        resources.apply(value);
    }
    public void reconcile(JsonNode gateway, GatewayTranslator.Result translation) {
        String name = name(gateway), uid = Resources.uid(gateway);
        // Invalid new Gateways need status, not idle workloads. Existing Gateways still receive
        // an empty snapshot when their last listener is revoked, so stale traffic is removed.
        if (translation.configuration().listeners().isEmpty() && resources.get("Deployment",Resources.namespace(gateway),name) == null) return;
        var account = object(gateway, "ServiceAccount", name); account.put("automountServiceAccountToken", false); apply(gateway, account);
        // Copy only explicitly configured runtime and trust material, never arbitrary customer Secrets.
        var runtime = resources.get("Secret", properties.namespace(), properties.runtimeSecret());
        var trust = resources.get("Secret", properties.namespace(), properties.trustSecret());
        if (runtime == null || trust == null || !trust.path("data").has("ca.crt"))
            throw new IllegalStateException("Runtime Secret and controller CA must exist before provisioning");
        var runtimeCopy = object(gateway, "Secret", name + "-runtime"); runtimeCopy.set("data", runtime.path("data")); apply(gateway, runtimeCopy);
        var trustCopy = object(gateway, "Secret", name + "-trust"); trustCopy.putObject("data").put("ca.crt", trust.at("/data/ca.crt").asText()); apply(gateway, trustCopy);
        var certificates = object(gateway, "Secret", name + "-certs"); var certData = certificates.putObject("data");
        translation.certificates().forEach((listener, secret) -> {
            certData.put(listener + ".crt", secret.at("/data/tls.crt").asText());
            certData.put(listener + ".key", secret.at("/data/tls.key").asText());
        });
        apply(gateway, certificates);
        var deployment = object(gateway, "Deployment", name);
        var spec = deployment.putObject("spec").put("replicas", properties.replicas());
        spec.putObject("selector").putObject("matchLabels").put(Resources.OWNER, uid);
        spec.putObject("strategy").put("type", "RollingUpdate").putObject("rollingUpdate").put("maxUnavailable", 0).put("maxSurge", 1);
        var template = spec.putObject("template");
        template.putObject("metadata").putObject("labels").put(Resources.OWNER, uid).put("app.kubernetes.io/component", "proxy");
        var pod = template.putObject("spec").put("serviceAccountName", name).put("automountServiceAccountToken", false).put("terminationGracePeriodSeconds", 40);
        pod.putObject("securityContext").put("runAsNonRoot", true).put("runAsUser", 10001).put("fsGroup", 10001);
        var container = pod.putArray("containers").addObject().put("name", "proxy").put("image", properties.image()).put("imagePullPolicy", "IfNotPresent");
        var security = container.putObject("securityContext").put("allowPrivilegeEscalation", false).put("readOnlyRootFilesystem", true);
        security.putObject("capabilities").putArray("drop").add("ALL");
        var limits = container.putObject("resources"); limits.putObject("requests").put("cpu", "100m").put("memory", "384Mi");
        limits.putObject("limits").put("memory", "1Gi");
        var ports = container.putArray("ports"); ports.addObject().put("name", "management").put("containerPort", 9091);
        // Numeric Service targetPorts don't require containerPort declarations. Keeping these out
        // avoids restarting proxies whenever a listener is added or removed.
        var env = container.putArray("env");
        new java.util.TreeMap<>(Map.of("SPRING_PROFILES_ACTIVE", "kubernetes", "SERVER_PORT", "9091", "MINIGATEWAY_KUBERNETES_ENABLED", "true",
                "MINIGATEWAY_KUBERNETES_GATEWAY_UID", uid, "MINIGATEWAY_KUBERNETES_CONTROLLER_URL", properties.url())).forEach((k,v) -> env.addObject().put("name", k).put("value", v));
        env.addObject().put("name", "POD_UID").putObject("valueFrom").putObject("fieldRef").put("fieldPath", "metadata.uid");
        container.putArray("envFrom").addObject().putObject("secretRef").put("name", name + "-runtime");
        for (String probe : List.of("readinessProbe", "livenessProbe", "startupProbe")) {
            var probeNode = container.putObject(probe).put("periodSeconds", 2).put("failureThreshold", "startupProbe".equals(probe) ? 90 : 3);
            probeNode.putObject("httpGet").put("port", 9091).put("path", "readinessProbe".equals(probe) ? "/actuator/health/readiness" : "/actuator/health/liveness");
        }
        var volumes = pod.putArray("volumes");
        volumes.addObject().put("name", "tmp").putObject("emptyDir");
        volumes.addObject().put("name", "trust").putObject("secret").put("secretName", name + "-trust");
        volumes.addObject().put("name", "certificates").putObject("secret").put("secretName", name + "-certs");
        volumes.addObject().put("name", "identity").putObject("projected").putArray("sources").addObject().putObject("serviceAccountToken")
                .put("audience", "minigateway-controller").put("expirationSeconds", 600).put("path", "token");
        var mounts = container.putArray("volumeMounts");
        new java.util.TreeMap<>(Map.of("tmp", "/tmp", "trust", "/var/run/controller-trust", "identity", "/var/run/controller-identity", "certificates", "/var/run/gateway-certs"))
                .forEach((k,v) -> mounts.addObject().put("name", k).put("mountPath", v).put("readOnly", !k.equals("tmp")));
        apply(gateway, deployment);
        var service = object(gateway, "Service", name); var serviceSpec = service.putObject("spec").put("type", "ClusterIP");
        serviceSpec.putObject("selector").put(Resources.OWNER, uid);
        var servicePorts = serviceSpec.putArray("ports");
        translation.configuration().listeners().stream().collect(java.util.stream.Collectors.toMap(GatewayApiConfiguration.Listener::port, l -> l, (a,b) -> a))
                .values().forEach(l -> servicePorts.addObject().put("name", "p" + l.port()).put("port", l.port()).put("targetPort", l.containerPort()).put("protocol", "TCP"));
        // A Service requires at least one port, including while every listener is rejected.
        if (servicePorts.isEmpty()) servicePorts.addObject().put("name", "unprogrammed").put("port", 65534).put("targetPort", 65534);
        apply(gateway, service);
        var pdb = object(gateway, "PodDisruptionBudget", name); var pdbSpec = pdb.putObject("spec").put("maxUnavailable", 1);
        pdbSpec.putObject("selector").putObject("matchLabels").put(Resources.OWNER, uid); apply(gateway, pdb);
        var policy = object(gateway, "NetworkPolicy", name);
        var policySpec = policy.putObject("spec"); policySpec.putObject("podSelector").putObject("matchLabels").put(Resources.OWNER, uid);
        policySpec.putArray("policyTypes").add("Ingress").add("Egress");
        var ingressPorts = policySpec.putArray("ingress").addObject().putArray("ports");
        desiredPorts(translation).forEach(port -> ingressPorts.addObject().put("protocol", "TCP").put("port", port));
        if (ingressPorts.isEmpty()) ingressPorts.addObject().put("protocol", "TCP").put("port", 65534);
        var egress = policySpec.putArray("egress");
        var dns = egress.addObject(); dns.putArray("to").addObject().putObject("namespaceSelector").putObject("matchLabels").put("kubernetes.io/metadata.name", "kube-system");
        dns.putArray("ports").addObject().put("protocol", "UDP").put("port", 53); ((tools.jackson.databind.node.ArrayNode)dns.path("ports")).addObject().put("protocol", "TCP").put("port", 53);
        var control = egress.addObject(); var peer = control.putArray("to").addObject();
        peer.putObject("namespaceSelector").putObject("matchLabels").put("kubernetes.io/metadata.name", properties.namespace());
        peer.putObject("podSelector").putObject("matchLabels").put("app", "minigateway-controller");
        control.putArray("ports").addObject().put("protocol", "TCP").put("port", 9443);
        for (String cidr : properties.backendCidrs()) egress.addObject().putArray("to").addObject().putObject("ipBlock").put("cidr", cidr);
        apply(gateway, policy);
    }
    private List<Integer> desiredPorts(GatewayTranslator.Result result) { return result.configuration().listeners().stream().map(GatewayApiConfiguration.Listener::containerPort).distinct().toList(); }
}
