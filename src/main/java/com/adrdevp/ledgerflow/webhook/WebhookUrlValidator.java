package com.adrdevp.ledgerflow.webhook;

import com.adrdevp.ledgerflow.common.exception.InvalidWebhookUrlException;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Validates outgoing webhook target URLs and blocks loopback/private/link-local addresses
 * to mitigate SSRF. Localhost HTTP targets are allowed only when {@code allowLocalhost=true}
 * (enabled in {@code dev} and {@code test} profiles).
 */
@Component
public class WebhookUrlValidator {

    private final boolean allowLocalhost;

    public WebhookUrlValidator(LedgerFlowProperties properties) {
        this.allowLocalhost = properties.webhook() != null && properties.webhook().allowLocalhost();
    }

    public String validateAndNormalize(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new InvalidWebhookUrlException("Webhook targetUrl must not be blank");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            throw new InvalidWebhookUrlException("Webhook targetUrl is not a valid URI");
        }

        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null || host.isBlank()) {
            throw new InvalidWebhookUrlException("Webhook targetUrl must include scheme and host");
        }

        String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        boolean isLocalhostLiteral = isLocalhostName(normalizedHost);

        if ("http".equals(normalizedScheme)) {
            if (!allowLocalhost || !isLocalhostLiteral) {
                throw new InvalidWebhookUrlException("Webhook targetUrl must use HTTPS");
            }
            return trimmed;
        }

        if (!"https".equals(normalizedScheme)) {
            throw new InvalidWebhookUrlException("Unsupported webhook URL scheme: " + scheme);
        }

        if (allowLocalhost && isLocalhostLiteral) {
            return trimmed;
        }

        if (isLocalhostLiteral) {
            throw new InvalidWebhookUrlException("Webhook targetUrl must not target localhost");
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            throw new InvalidWebhookUrlException("Webhook targetUrl host could not be resolved: " + host);
        }

        for (InetAddress address : addresses) {
            if (isForbiddenAddress(address)) {
                throw new InvalidWebhookUrlException("Webhook targetUrl resolves to a private or restricted IP address");
            }
        }
        return trimmed;
    }

    private boolean isLocalhostName(String host) {
        return "localhost".equals(host) || "127.0.0.1".equals(host) || "::1".equals(host) || "[::1]".equals(host);
    }

    private boolean isForbiddenAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // CGNAT 100.64.0.0/10
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
        } else if (bytes.length == 16) {
            // IPv6 Unique Local Address fc00::/7
            int first = bytes[0] & 0xFE;
            if (first == 0xFC) {
                return true;
            }
        }
        return false;
    }
}
