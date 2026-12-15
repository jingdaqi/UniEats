package io.unieats.order.wxpay;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechat.pay.java.core.notification.RequestParam;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class WechatNotificationTest {
    @TempDir
    Path temp;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String PUB_ID = "PUB_KEY_ID_00001";
    private static final String ORDER = "a".repeat(32);

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String base64(byte[] value) {
        return Base64.getEncoder().encodeToString(value);
    }

    private Path pem(String label, String type, byte[] data) throws Exception {
        Path file = temp.resolve(label);
        return Files.writeString(file,
                "-----BEGIN " + type + "-----\n" + base64(data) + "\n-----END " + type + "-----\n");
    }

    @Test
    void authenticProviderMessageIsVerifiedAndDecrypted() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var platform = generator.generateKeyPair();
        var merchant = generator.generateKeyPair();
        var env = new MockEnvironment().withProperty("WX_APP_ID", "wx-test").withProperty("WX_MERCHANT_ID", "100001")
                .withProperty("WX_PAY_ENABLED", "true").withProperty("WX_NOTIFY_URL", "https://example.test/notify")
                .withProperty("WX_PUBLIC_KEY_ID", PUB_ID).withProperty("WX_CERT_SERIAL", "ABC123")
                .withProperty("WX_PRIVATE_KEY_PATH",
                        pem("merchant.pem", "PRIVATE KEY", merchant.getPrivate().getEncoded()).toString())
                .withProperty("WX_PUBLIC_KEY_PATH",
                        pem("platform.pem", "PUBLIC KEY", platform.getPublic().getEncoded()).toString())
                .withProperty("WX_API_V3_KEY", V3_KEY).withProperty("SERVICE_KEY", "test-service-key");
        var pay = new WechatPay(env, RestClient.builder());
        var valid = signed(platform, "100001");
        var parsed = pay.verify(valid);
        assertEquals(ORDER, parsed.getOutTradeNo());
        assertEquals(1800, parsed.getAmount().getTotal());
        assertThrows(ResponseStatusException.class, () -> pay.verify(signed(merchant, "100001")));
        assertThrows(ResponseStatusException.class, () -> pay.verify(signed(platform, "other-merchant")));
    }

    private RequestParam signed(KeyPair signer, String merchantId) throws Exception {
        byte[] plain = JSON.writeValueAsBytes(Map.of("appid", "wx-test", "mchid", merchantId, "out_trade_no", ORDER,
                "trade_state", "SUCCESS", "trade_type", "JSAPI", "transaction_id", "tx123", "amount",
                Map.of("currency", "CNY", "total", 1800)));
        String nonce = "testnonce123", associated = "transaction";
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(utf8(V3_KEY), "AES"),
                new GCMParameterSpec(128, utf8(nonce)));
        cipher.updateAAD(utf8(associated));
        String body = JSON.writeValueAsString(
                Map.of("event_type", "TRANSACTION.SUCCESS", "resource", Map.of("algorithm", "AEAD_AES_256_GCM",
                        "nonce", nonce, "associated_data", associated, "ciphertext", base64(cipher.doFinal(plain)))));
        String timestamp = Long.toString(Instant.now().getEpochSecond()), wsNonce = "nonce";
        var signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(signer.getPrivate());
        signature.update(utf8(timestamp + "\n" + wsNonce + "\n" + body + "\n"));
        return new RequestParam.Builder().serialNumber(PUB_ID).timestamp(timestamp).nonce(wsNonce).body(body)
                .signature(base64(signature.sign())).build();
    }
}
