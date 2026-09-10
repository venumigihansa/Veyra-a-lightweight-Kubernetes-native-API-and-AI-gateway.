package com.gihansa.controller;

import com.gihansa.kubernetes.Resources;
import io.fabric8.kubernetes.api.model.GenericKubernetesResource;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.ResourceEventHandler;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Informers relist after watch loss. Never translate a partially synchronized cache. */
@Component
public final class ResourceCache {
    private final KubernetesClient client;
    private final Resources resources;
    private final Map<String, SharedIndexInformer<GenericKubernetesResource>> informers = new ConcurrentHashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean(true);
    public ResourceCache(KubernetesClient client, Resources resources) { this.client = client; this.resources = resources; }
    @PostConstruct void start() {
        for (String name : List.of("gatewayclasses", "gateways", "httproutes", "referencegrants")) {
            var crd = client.apiextensions().v1().customResourceDefinitions().withName(name + ".gateway.networking.k8s.io").get();
            if (crd == null || crd.getMetadata().getAnnotations() == null
                    || !"v1.5.0".equals(crd.getMetadata().getAnnotations().get("gateway.networking.k8s.io/bundle-version"))
                    || !"standard".equals(crd.getMetadata().getAnnotations().get("gateway.networking.k8s.io/channel")))
                throw new IllegalStateException("Install Gateway API v1.5.0 Standard CRDs before starting MiniGateway");
        }
        for (String kind : Resources.KINDS) {
            var informer = client.genericKubernetesResources(Resources.api(kind), kind).inAnyNamespace()
                    .inform(new ResourceEventHandler<GenericKubernetesResource>() {
                        public void onAdd(GenericKubernetesResource value) { dirty.set(true); }
                        public void onUpdate(GenericKubernetesResource old, GenericKubernetesResource value) { dirty.set(true); }
                        public void onDelete(GenericKubernetesResource value, boolean unknown) { dirty.set(true); }
                    }, 60_000);
            informers.put(kind, informer);
        }
    }
    public boolean synced() { return informers.size() == Resources.KINDS.size() && informers.values().stream().allMatch(SharedIndexInformer::hasSynced); }
    public boolean takeDirty() { return dirty.getAndSet(false); }
    public void retry() { dirty.set(true); }
    public Map<String,List<JsonNode>> snapshot() {
        Map<String,List<JsonNode>> result = new HashMap<>();
        informers.forEach((kind, informer) -> result.put(kind, informer.getIndexer().list().stream().map(resources::json)
                .sorted(Comparator.comparing(Resources::namespace).thenComparing(Resources::name)).toList()));
        return Map.copyOf(result);
    }
    @PreDestroy void close() { informers.values().forEach(SharedIndexInformer::stop); }
}
