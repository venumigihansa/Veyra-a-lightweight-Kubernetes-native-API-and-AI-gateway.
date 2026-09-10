package com.gihansa.gateway.model;

public record PolicyBinding(
        String id,
        PolicyType policyType,
        String policyId,
        PolicyScope scope,
        String resourceId,
        int order,
        boolean enabled) {
}
