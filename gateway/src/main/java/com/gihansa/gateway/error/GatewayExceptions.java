package com.gihansa.gateway.error;

import org.springframework.http.HttpStatus;

public final class GatewayExceptions {
    private GatewayExceptions() {
    }

    public static GatewayException routeNotFound() {
        return new GatewayException("ROUTE_NOT_FOUND", HttpStatus.NOT_FOUND, "No route matched the request");
    }

    public static GatewayException requestTooLarge(long maximum) {
        return new GatewayException("REQUEST_TOO_LARGE", HttpStatus.CONTENT_TOO_LARGE,
                "Request body exceeds the maximum of " + maximum + " bytes");
    }

    public static GatewayException badGateway(Throwable cause) {
        return new GatewayException("BACKEND_UNAVAILABLE", HttpStatus.BAD_GATEWAY,
                "The upstream service could not be reached", cause);
    }

    public static GatewayException timeout(Throwable cause) {
        return new GatewayException("BACKEND_TIMEOUT", HttpStatus.GATEWAY_TIMEOUT,
                "The upstream service did not respond in time", cause);
    }
}
