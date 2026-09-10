package com.gihansa.controlplane.kubernetes;

import com.gihansa.kubernetes.Resources;
import com.gihansa.controlplane.admin.AdminClientRepository;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class KubernetesAdminControllerTest {
    private final JsonMapper json=JsonMapper.builder().build();
    private final Resources resources=mock(Resources.class);
    private final KubernetesClient client=mock(KubernetesClient.class);
    private final AdminClientRepository audit=mock(AdminClientRepository.class);
    private KubernetesAdminController controller() { return new KubernetesAdminController(List.of("apps"),resources,client,audit,json); }
    @Test void rejectsOtherNamespacesAndCustomerServiceWritesBeforeClusterAccess() {
        assertThatThrownBy(()->controller().get("other","gateways","public")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->controller().create("apps","services",json.createObjectNode(),()->"admin")).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(resources,client,audit);
    }
    @Test void neverTakesOwnershipOfGitOpsOrUnlabelledResources() {
        assertThat(KubernetesAdminController.externallyManaged(json.readTree("{\"metadata\":{\"name\":\"r\"}}"))).isTrue();
        var value=json.readTree("""
          {"metadata":{"labels":{"minigateway.io/managed-by":"admin-ui"},"managedFields":[{"manager":"kustomize-controller"}]}}
          """);
        assertThat(KubernetesAdminController.externallyManaged(value)).isTrue();
    }
    @Test void staleEditCannotOverwriteNewerResource() {
        var old=json.readTree("""
          {"metadata":{"name":"route","resourceVersion":"2","labels":{"minigateway.io/managed-by":"admin-ui"}},"spec":{}}
          """);
        when(resources.get("HTTPRoute","apps","route")).thenReturn(old);
        when(audit.audit(anyString(),anyString(),anyString(),anyString(),anyString())).thenReturn(Mono.empty());
        var body=json.readTree("{\"metadata\":{\"name\":\"route\",\"resourceVersion\":\"1\"},\"spec\":{}}");
        assertThatThrownBy(()->controller().update("apps","httproutes","route",body,()->"admin").block())
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        verify(resources,never()).replace(any()); verifyNoInteractions(client);
    }
}
