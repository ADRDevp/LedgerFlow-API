package com.adrdevp.ledgerflow.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

    private WebhookCryptoService cryptoService;

    @BeforeEach
    void setUp() {
        LedgerFlowProperties properties = new LedgerFlowProperties(
                null,
                null,
                null,
                null,
                new LedgerFlowProperties.Webhook("test-encryption-key-at-least-32-bytes-long", true, 5, 30, 30000),
                null,
                null,
                null,
                null
        );
        cryptoService = new WebhookCryptoService(properties);
    }

    @Test
    void verifiesValidHmacSha256SignatureAndRejectsTampering() {
        String secret = cryptoService.generateSecret();
        String timestamp = "1735390000";
        String body = "{\"event\":\"TRANSACTION_POSTED\",\"data\":{\"amount\":\"100.00\"}}";

        String signature = cryptoService.signPayload(secret, timestamp, body);

        assertThat(signature).startsWith("sha256=").hasSize(71);
        assertThat(cryptoService.verifySignature(secret, timestamp, body, signature)).isTrue();
        assertThat(cryptoService.verifySignature(secret, timestamp, body + " ", signature)).isFalse();
        assertThat(cryptoService.verifySignature(secret, "1735390001", body, signature)).isFalse();
        assertThat(cryptoService.verifySignature("whsec_wrong", timestamp, body, signature)).isFalse();
        assertThat(cryptoService.verifySignature(secret, timestamp, body, "md5=abc")).isFalse();
        assertThat(cryptoService.verifySignature(secret, timestamp, body, null)).isFalse();
    }

    @Test
    void encryptsAndDecryptsSecretsWithAes256Gcm() {
        String secret = cryptoService.generateSecret();
        String encrypted1 = cryptoService.encryptSecret(secret);
        String encrypted2 = cryptoService.encryptSecret(secret);

        assertThat(encrypted1).startsWith("v1:").isNotEqualTo(encrypted2);
        assertThat(cryptoService.decryptSecret(encrypted1)).isEqualTo(secret);
        assertThat(cryptoService.decryptSecret(encrypted2)).isEqualTo(secret);
    }
}
