package com.gihansa.controlplane.kubernetes;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
public class KubernetesModeController {
    @GetMapping("/api/v1/kubernetes/mode")
    public Map<String,Boolean> mode(@Value("${minigateway.kubernetes.enabled:false}") boolean enabled) { return Map.of("enabled", enabled); }
}
