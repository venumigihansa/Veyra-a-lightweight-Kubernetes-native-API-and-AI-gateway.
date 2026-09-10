package com.gihansa.gateway.proxy;

import com.gihansa.gateway.model.RouteDefinition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ServerWebExchange;
import tools.jackson.databind.JsonNode;
import java.net.URI;
import java.util.Locale;

/** Gateway API filters operate on headers/URIs, never by aggregating a streamed body. */
public final class GatewayApiFilters {
    private GatewayApiFilters() {}
    public static void headers(RouteDefinition route, String phase, HttpHeaders headers) {
        if (route.apiRule() == null) return;
        for (JsonNode filter : route.apiRule().filters()) {
            JsonNode modifier = filter.path(phase);
            for (JsonNode name : modifier.path("remove")) if (safe(name.asText())) headers.remove(name.asText());
            for (JsonNode entry : modifier.path("set")) if (safe(entry.path("name").asText()))
                headers.set(entry.path("name").asText(), entry.path("value").asText());
            for (JsonNode entry : modifier.path("add")) if (safe(entry.path("name").asText()))
                headers.add(entry.path("name").asText(), entry.path("value").asText());
        }
    }
    private static boolean safe(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return !n.startsWith("x-authenticated-") && !n.startsWith("x-forwarded-") && !java.util.Set.of(
                "authorization", "proxy-authorization", "cookie", "x-api-key", "host", "connection", "transfer-encoding",
                "content-length", "upgrade", "te", "trailer", "forwarded").contains(n);
    }
    public static String rewritePath(RouteDefinition route, String rawPath, JsonNode modifier) {
        String type = modifier.path("type").asText();
        if ("ReplaceFullPath".equals(type)) return modifier.path("replaceFullPath").asText();
        if ("ReplacePrefixMatch".equals(type)) {
            String prefix = route.apiRule().path().replaceAll("/+$", "");
            String replacement = modifier.path("replacePrefixMatch").asText().replaceAll("/+$", "");
            String suffix = rawPath.substring(prefix.length());
            String result = replacement + suffix;
            return result.isEmpty() ? "/" : result;
        }
        return rawPath;
    }
    public static boolean redirect(RouteDefinition route, ServerWebExchange exchange) {
        if (route.apiRule() == null) return false;
        for (JsonNode filter : route.apiRule().filters()) if (filter.has("requestRedirect")) {
            JsonNode redirect = filter.path("requestRedirect");
            URI incoming = exchange.getRequest().getURI();
            String scheme = redirect.path("scheme").asText(incoming.getScheme());
            String hostname = redirect.path("hostname").asText(incoming.getHost());
            int port = redirect.has("port") ? redirect.path("port").asInt() : redirect.has("scheme")
                    ? "https".equals(scheme) ? 443 : 80 : incoming.getPort();
            String authority = hostname + (port > 0 && !(port == 80 && "http".equals(scheme)) && !(port == 443 && "https".equals(scheme)) ? ":" + port : "");
            String path = rewritePath(route, incoming.getRawPath(), redirect.path("path"));
            String query = incoming.getRawQuery() == null ? "" : "?" + incoming.getRawQuery();
            exchange.getResponse().setStatusCode(HttpStatusCode.valueOf(redirect.path("statusCode").asInt(302)));
            exchange.getResponse().getHeaders().setLocation(URI.create(scheme + "://" + authority + path + query));
            headers(route, "responseHeaderModifier", exchange.getResponse().getHeaders());
            return true;
        }
        return false;
    }
}
