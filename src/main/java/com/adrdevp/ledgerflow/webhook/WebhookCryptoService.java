package com.adrdevp.ledgerflow.webhook;

import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Generates webhook signing secrets, encrypts/decrypts them at rest using AES-256-GCM
 * (key derived via SHA-256 from {@code WEBHOOK_ENCRYPTION_KEY}), and computes
 * {@code X-LedgerFlow-Signature: sha256=<hmac_hex>} HMAC-SHA256 signatures.
 */
@Service
public class WebhookCryptoService {

    private static final String AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int SECRET_RANDOM_BYTES = 24;
    private static final String VERSION_PREFIX = "v1:";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SecretKey encryptionKey;

    public WebhookCryptoService(LedgerFlowProperties properties) {
        String rawKey = (properties.webhook() != null && properties.webhook().encryptionKey() != null)
                ? properties.webhook().encryptionKey()
                : "";
        if (rawKey.isBlank()) {
            throw new IllegalStateException("WEBHOOK_ENCRYPTION_KEY must not be blank");
        }
        this.encryptionKey = deriveAes256Key(rawKey);
    }

    public String generateSecret() {
        byte[] bytes = new byte[SECRET_RANDOM_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String encryptSecret(String plaintextSecret) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintextSecret.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder encoder = Base64.getEncoder();
            return VERSION_PREFIX + encoder.encodeToString(iv) + ":" + encoder.encodeToString(ciphertext);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to encrypt webhook secret", ex);
        }
    }

    public String decryptSecret(String encryptedValue) {
        if (encryptedValue == null || !encryptedValue.startsWith(VERSION_PREFIX)) {
            throw new IllegalStateException("Unsupported encrypted webhook secret format");
        }
        String[] parts = encryptedValue.substring(VERSION_PREFIX.length()).split(":", 2);
        if (parts.length != 2) {
            throw new IllegalStateException("Malformed encrypted webhook secret payload");
        }
        try {
            Base64.Decoder decoder = Base64.getDecoder();
            byte[] iv = decoder.decode(parts[0]);
            byte[] ciphertext = decoder.decode(parts[1]);
            Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to decrypt webhook secret", ex);
        }
    }

    public String signPayload(String plaintextSecret, String timestamp, String rawJsonBody) {
        String signedContent = timestamp + "." + rawJsonBody;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(plaintextSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(signedContent.getBytes(StandardCharsets.UTF_8));
            return "sha256=" + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 webhook signature", ex);
        }
    }

    /**
     * Verifies an incoming {@code X-LedgerFlow-Signature} header in constant time using
     * {@link MessageDigest#isEqual(byte[], byte[])} to prevent timing side-channel attacks.
     */
    public boolean verifySignature(String plaintextSecret, String timestamp, String rawJsonBody, String receivedSignature) {
        if (plaintextSecret == null || timestamp == null || rawJsonBody == null || receivedSignature == null) {
            return false;
        }
        String trimmed = receivedSignature.trim();
        if (!trimmed.startsWith("sha256=")) {
            return false;
        }
        String expected = signPayload(plaintextSecret, timestamp, rawJsonBody);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                trimmed.getBytes(StandardCharsets.UTF_8)
        );
    }

    private SecretKey deriveAes256Key(String rawKey) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = sha256.digest(rawKey.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(keyBytes, "AES");
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 is not available for webhook key derivation", ex);
        }
    }
}
