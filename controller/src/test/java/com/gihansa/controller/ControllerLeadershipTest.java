package com.gihansa.controller;

import com.gihansa.kubernetes.Resources;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class ControllerLeadershipTest {
    @Test void leaseUsesKubernetesMicrosecondTimestampAndFencesOnApiFailure() {
        var resources=mock(Resources.class);var json=JsonMapper.builder().build();
        var properties=new ControllerProperties("minigateway","pod-a",null,"integration-only-32-character-secret",null,null,null,2,null);
        var election=new ControllerLeadership(resources,properties,json);
        when(resources.create(any())).thenAnswer(call->{
            JsonNode lease=call.getArgument(0);
            assertThat(lease.at("/spec/renewTime").asText()).matches(".*\\.[0-9]{6}Z");
            return lease;
        });
        assertThat(election.renew()).isTrue();
        when(resources.get(anyString(),anyString(),anyString())).thenThrow(new RuntimeException("API unavailable"));
        assertThat(election.renew()).isFalse();
    }
}
