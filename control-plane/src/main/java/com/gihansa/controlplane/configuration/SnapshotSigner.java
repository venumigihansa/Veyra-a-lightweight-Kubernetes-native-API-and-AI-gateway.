package com.gihansa.controlplane.configuration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.gihansa.controlplane.config.ConfigurationDistributionProperties;
import org.springframework.stereotype.Component;

@Component
public final class SnapshotSigner {
    private final byte[] secret;

    public SnapshotSigner(ConfigurationDistributionProperties properties) {
        this.secret = properties.sharedSecret().getBytes(StandardCharsets.UTF_8);
    }

    public String sign(long version, String checksum) {
        if (secret.length < 32) throw new IllegalStateException("Snapshot signing secret must be at least 32 characters");
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(hmac.doFinal(payload(version, checksum)));
        } catch (java.security.GeneralSecurityException failure) {
            throw new IllegalStateException("Cannot sign gateway snapshot", failure);
        }
    }

    public boolean authenticates(String candidate) {
        return candidate != null && MessageDigest.isEqual(secret, candidate.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] payload(long version, String checksum) {
        return (version + ":" + checksum).getBytes(StandardCharsets.UTF_8);
    }
}
