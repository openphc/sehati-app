package org.openphc.demo.sehati.push;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * VAPID keys for Web Push (base64url raw P-256: 65-byte public point, 32-byte private scalar) and the contact
 * subject. Secrets come from the environment (harness .env); with no keys, notices are stored but not pushed.
 */
@ConfigurationProperties("sehati.vapid")
public record VapidProperties(String publicKey, String privateKey, String subject) {

    public boolean configured() {
        return publicKey != null && !publicKey.isBlank() && privateKey != null && !privateKey.isBlank();
    }
}
