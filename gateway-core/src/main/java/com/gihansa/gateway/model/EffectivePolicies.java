package com.gihansa.gateway.model;

import java.util.List;

public record EffectivePolicies(
        AuthenticationPolicy authentication,
        List<NamedTrafficPolicy> traffic) {

    public EffectivePolicies {
        authentication = authentication == null ? AuthenticationPolicy.PUBLIC : authentication;
        traffic = traffic == null ? List.of() : List.copyOf(traffic);
    }
}
