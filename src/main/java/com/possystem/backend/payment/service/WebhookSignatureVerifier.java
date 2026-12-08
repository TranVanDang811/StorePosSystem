package com.possystem.backend.payment.service;

import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.payment.dto.WebhookPaymentPayload;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Verifies cryptographic HMAC-SHA256 signatures on incoming Payment Gateway webhooks
 * using constant-time digest comparison to prevent payment spoofing.
 */
@Slf4j
@Component
public class WebhookSignatureVerifier {

    private static final String DEV_DEFAULT_SECRET = "dev-pos-webhook-hmac-secret-change-in-prod";

    @Autowired(required = false)
    private Environment environment;

    @Value("${app.webhook.verify-signature:true}")
    private boolean verifySignature = true;

    @Value("${app.webhook.secret:}")
    private String defaultSecret;

    @Value("${app.webhook.vnpay-secret:}")
    private String vnpaySecret;

    @Value("${app.webhook.momo-secret:}")
    private String momoSecret;

    @Value("${app.webhook.vietqr-secret:}")
    private String vietqrSecret;

    @PostConstruct
    public void validateProductionSecrets() {
        boolean isProd = environment != null
                && java.util.Arrays.asList(environment.getActiveProfiles()).contains("prod");
        if (!isProd || !verifySignature) {
            return;
        }
        boolean hasValidDefault = defaultSecret != null
                && !defaultSecret.isBlank()
                && !DEV_DEFAULT_SECRET.equals(defaultSecret);
        boolean hasProviderSecret = (vnpaySecret != null && !vnpaySecret.isBlank())
                || (momoSecret != null && !momoSecret.isBlank())
                || (vietqrSecret != null && !vietqrSecret.isBlank());
        if (!hasValidDefault && !hasProviderSecret) {
            throw new IllegalStateException(
                    "SECURITY MISCONFIGURATION: WEBHOOK_SECRET (or provider-specific webhook secrets) must be configured in production!");
        }
    }

    public void verifyOrThrow(String provider, String signatureHeader, WebhookPaymentPayload payload) {
        if (!verifySignature) {
            return;
        }

        String secret = resolveSecret(provider);
        if (secret == null || secret.isBlank()) {
            log.error("Webhook signature verification enabled but secret is missing for provider {}", provider);
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Cấu hình khóa bảo mật webhook chưa được thiết lập");
        }

        String providedSignature = (signatureHeader != null && !signatureHeader.isBlank())
                ? signatureHeader.trim()
                : (payload != null && payload.getSignature() != null ? payload.getSignature().trim() : null);

        if (providedSignature == null || providedSignature.isBlank()) {
            log.warn("Rejected unsigned webhook call for provider={}, orderId={}",
                    provider, payload != null ? payload.getOrderId() : null);
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Thiếu chữ ký xác thực webhook");
        }

        String normalizedProvided = providedSignature.replaceFirst("(?i)^sha256=", "").toLowerCase(Locale.ROOT);
        String expectedHex = computeHmacSha256(secret, buildCanonicalString(provider, payload));

        boolean valid = MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                normalizedProvided.getBytes(StandardCharsets.UTF_8));

        if (!valid) {
            log.warn("Rejected webhook with invalid signature for provider={}, orderId={}",
                    provider, payload != null ? payload.getOrderId() : null);
            throw new AppException(ErrorCode.UNAUTHENTICATED, "Chữ ký webhook không hợp lệ");
        }
    }

    public static String buildCanonicalString(String provider, WebhookPaymentPayload payload) {
        String safeProvider = provider != null ? provider.trim().toUpperCase(Locale.ROOT) : "GENERIC";
        String safeOrderId = payload != null && payload.getOrderId() != null ? payload.getOrderId().trim() : "";
        BigDecimal amt = payload != null ? payload.getAmount() : null;
        String safeAmount = amt != null ? amt.stripTrailingZeros().toPlainString() : "";
        String safeTxn = payload != null && payload.getTransactionId() != null ? payload.getTransactionId().trim() : "";
        String safeStatus = payload != null && payload.getStatus() != null ? payload.getStatus().trim().toUpperCase(Locale.ROOT) : "";
        return safeProvider + "|" + safeOrderId + "|" + safeAmount + "|" + safeTxn + "|" + safeStatus;
    }

    public static String computeHmacSha256(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(keySpec);
            byte[] raw = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw).toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute webhook HMAC signature", e);
        }
    }

    private String resolveSecret(String provider) {
        if (provider != null) {
            String upper = provider.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("VNPAY") && vnpaySecret != null && !vnpaySecret.isBlank()) {
                return vnpaySecret;
            }
            if (upper.contains("MOMO") && momoSecret != null && !momoSecret.isBlank()) {
                return momoSecret;
            }
            if ((upper.contains("VIETQR") || upper.contains("BANK")) && vietqrSecret != null && !vietqrSecret.isBlank()) {
                return vietqrSecret;
            }
        }
        return defaultSecret;
    }
}
