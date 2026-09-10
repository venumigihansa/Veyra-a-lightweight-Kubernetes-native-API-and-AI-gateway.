package com.gihansa.gateway.kubernetes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class SnapshotIntegrity {
    private SnapshotIntegrity() {}
    public static String configurationChecksum(tools.jackson.databind.ObjectMapper mapper, GatewayApiConfiguration configuration) {
        return checksum(canonical(mapper.valueToTree(configuration)));
    }
    private static String canonical(tools.jackson.databind.JsonNode value) {
        if (value.isObject()) {
            var fields = new java.util.TreeMap<String,String>();
            value.properties().forEach(e -> fields.put(e.getKey(), canonical(e.getValue())));
            return fields.entrySet().stream().map(e -> tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(e.getKey()) + ":" + e.getValue())
                    .collect(java.util.stream.Collectors.joining(",", "{", "}"));
        }
        if (value.isArray()) {
            java.util.List<String> entries = new java.util.ArrayList<>(); value.forEach(v -> entries.add(canonical(v)));
            return String.join(",", entries).transform(s -> "[" + s + "]");
        }
        return value.toString();
    }
    public static String checksum(String document) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes(document))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static String signature(String secret, String uid, long revision, String checksum) {
        if (secret.length() < 32) throw new IllegalArgumentException("Snapshot signing secret must have at least 32 characters");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(bytes(secret), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(bytes("1:" + uid + ":" + revision + ":" + checksum)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static boolean equal(String a, String b) { return a != null && b != null && MessageDigest.isEqual(bytes(a), bytes(b)); }
    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
