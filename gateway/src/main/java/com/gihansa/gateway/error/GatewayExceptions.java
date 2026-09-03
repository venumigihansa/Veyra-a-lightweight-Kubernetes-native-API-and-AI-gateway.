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

    public static GatewayException upstreamUnavailable() {
        return new GatewayException("UPSTREAM_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "No eligible upstream target is available");
    }

    public static GatewayException timeout(Throwable cause) {
        return new GatewayException("BACKEND_TIMEOUT", HttpStatus.GATEWAY_TIMEOUT,
                "The upstream service did not respond in time", cause);
    }

    public static GatewayException unauthorized() {
        return new GatewayException("AUTHENTICATION_REQUIRED", HttpStatus.UNAUTHORIZED,
                "A valid credential is required");
    }

    public static GatewayException forbidden() {
        return new GatewayException("INSUFFICIENT_SCOPE", HttpStatus.FORBIDDEN,
                "The authenticated client is not permitted to use this route");
    }

    public static GatewayException tooManyRequests(long retryAfterSeconds) {
        return new GatewayException("RATE_LIMIT_EXCEEDED", HttpStatus.TOO_MANY_REQUESTS,
                "The traffic policy was exceeded; retry in " + retryAfterSeconds + " seconds");
    }

    public static GatewayException rateLimiterUnavailable(Throwable cause) {
        return new GatewayException("RATE_LIMITER_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Traffic policy enforcement is temporarily unavailable", cause);
    }

    public static GatewayException authenticationUnavailable(Throwable cause) {
        return new GatewayException("AUTHENTICATION_SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Authentication is temporarily unavailable", cause);
    }

    public static GatewayException invalidRequest(String message) {
        return new GatewayException("INVALID_REQUEST", HttpStatus.BAD_REQUEST, message);
    }
}
