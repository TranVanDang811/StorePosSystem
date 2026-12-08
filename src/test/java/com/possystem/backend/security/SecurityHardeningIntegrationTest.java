package com.possystem.backend.security;

import com.possystem.backend.payment.dto.WebhookPaymentPayload;
import com.possystem.backend.payment.service.WebhookSignatureVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.outbox.worker-enabled=false",
        "app.outbox.transport=local",
        "app.webhook.verify-signature=true",
        "app.webhook.secret=test-webhook-secret-key-2026"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityHardeningIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.webhook.secret}")
    private String webhookSecret;

    @Test
    @WithMockUser(username = "customer01", roles = {"CUSTOMER"})
    @DisplayName("Security Integration: Tài khoản CUSTOMER bị chặn (403) khi gọi Shift API")
    void shiftsCurrent_AsCustomer_ReturnsForbidden() throws Exception {
        mockMvc.perform(get("/shifts/current"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "employee01", roles = {"EMPLOYEE"})
    @DisplayName("Security Integration: Tài khoản EMPLOYEE bị chặn (403) khi xem lịch sử kết toán ca")
    void shiftHistory_AsEmployee_ReturnsForbidden() throws Exception {
        mockMvc.perform(get("/shifts/history"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "employee01", roles = {"EMPLOYEE"})
    @DisplayName("Security Integration: Tài khoản EMPLOYEE bị chặn (403) khi truy cập Actuator Prometheus")
    void actuatorPrometheus_AsEmployee_ReturnsForbidden() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Security Integration: Webhook không có chữ ký HMAC hợp lệ bị từ chối 401")
    void webhookVietQr_Unsigned_ReturnsUnauthorized() throws Exception {
        String body = """
                {
                  "orderId": "ORD-NONE-01",
                  "amount": 50000,
                  "transactionId": "TXN-FAKE-01",
                  "status": "PAID"
                }
                """;

        mockMvc.perform(post("/payments/webhook/vietqr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Security Integration: Webhook có chữ ký HMAC-SHA256 hợp lệ đi qua lớp xác thực chữ ký")
    void webhookVietQr_ValidHmacSignature_PassesSignatureVerification() throws Exception {
        WebhookPaymentPayload payload = WebhookPaymentPayload.builder()
                .orderId("ORD-NOT-FOUND-999")
                .amount(BigDecimal.valueOf(50000))
                .transactionId("TXN-HMAC-OK-01")
                .status("PAID")
                .build();

        String canonical = WebhookSignatureVerifier.buildCanonicalString("VIETQR", payload);
        String signature = WebhookSignatureVerifier.computeHmacSha256(webhookSecret, canonical);

        String body = """
                {
                  "orderId": "ORD-NOT-FOUND-999",
                  "amount": 50000,
                  "transactionId": "TXN-HMAC-OK-01",
                  "status": "PAID"
                }
                """;

        mockMvc.perform(post("/payments/webhook/vietqr")
                        .header("X-Webhook-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.result.success").value(false));
    }
}
