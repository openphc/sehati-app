package org.openphc.demo.sehati.push;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/** VAPID keys in the format demo/up.sh writes (base64url raw P-256) load; no keys means push is off. */
class WebPushGatewayTest {

    @Test
    void rawBase64UrlKeysLoad() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        var kp = g.generateKeyPair();
        ECPublicKey pub = (ECPublicKey) kp.getPublic();
        byte[] point = new byte[65];
        point[0] = 4;
        System.arraycopy(fixed32(pub.getW().getAffineX()), 0, point, 1, 32);
        System.arraycopy(fixed32(pub.getW().getAffineY()), 0, point, 33, 32);
        byte[] priv = fixed32(((ECPrivateKey) kp.getPrivate()).getS());
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();

        WebPushGateway gw = new WebPushGateway(new VapidProperties(b64.encodeToString(point), b64.encodeToString(priv),
                "mailto:sehati-demo@example.com"));
        assertThat(gw.enabled()).isTrue();
    }

    @Test
    void noKeys_pushIsOff() throws Exception {
        assertThat(new WebPushGateway(new VapidProperties("", "", "mailto:x@example.com")).enabled()).isFalse();
    }

    private static byte[] fixed32(BigInteger v) {
        byte[] raw = v.toByteArray();
        byte[] out = new byte[32];
        int n = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - n, out, 32 - n, n);
        return out;
    }
}
