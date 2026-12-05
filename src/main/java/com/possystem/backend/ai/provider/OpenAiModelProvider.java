package com.possystem.backend.ai.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.possystem.backend.ai.dto.AiChatResponse;
import com.possystem.backend.ai.tools.PosBusinessAiTools;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

@Slf4j
@Primary
@Component
@FieldDefaults(level = AccessLevel.PRIVATE)
public class OpenAiModelProvider implements AiModelProvider {

    static final Locale VN_LOCALE = new Locale("vi", "VN");

    final ObjectProvider<org.springframework.ai.openai.OpenAiChatModel> openAiChatModelProvider;
    final FallbackLocalAiProvider fallbackProvider;
    final PosBusinessAiTools businessTools;
    final ObjectMapper objectMapper;

    @Value("${app.ai.provider:openai}")
    String configuredProvider;

    @Value("${spring.ai.openai.api-key:mock-key}")
    String apiKey;

    @Value("${spring.ai.openai.base-url:https://generativelanguage.googleapis.com}")
    String baseUrl;

    @Value("${spring.ai.openai.chat.options.model:gemini-2.5-flash}")
    String modelName;

    public OpenAiModelProvider(
            ObjectProvider<org.springframework.ai.openai.OpenAiChatModel> openAiChatModelProvider,
            FallbackLocalAiProvider fallbackProvider,
            PosBusinessAiTools businessTools,
            ObjectMapper objectMapper) {
        this.openAiChatModelProvider = openAiChatModelProvider;
        this.fallbackProvider = fallbackProvider;
        this.businessTools = businessTools;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getProviderName() {
        return (baseUrl != null && baseUrl.contains("generativelanguage.googleapis.com")) ? "gemini" : "openai";
    }

    @Override
    public String getModelName() {
        return modelName;
    }

    @Override
    public AiChatResponse chat(String userId, String conversationId, String userMessage, List<String> conversationHistory) {
        String safeMessage = userMessage != null ? userMessage : "";

        // Enforce read-only security guardrails locally before contacting any external LLM
        if ("local-fallback".equalsIgnoreCase(configuredProvider)
                || fallbackProvider.isSecurityViolation(safeMessage.trim().toLowerCase(VN_LOCALE))) {
            return fallbackProvider.chat(userId, conversationId, safeMessage, conversationHistory);
        }

        // If API key is mock or absent, or in offline/test environment, delegate directly to fallback
        if (apiKey == null || apiKey.isBlank() || "mock-key".equalsIgnoreCase(apiKey) || apiKey.startsWith("test-")) {
            log.debug("Using fallback AI provider since external AI API key is mock/unconfigured");
            return fallbackProvider.chat(userId, conversationId, safeMessage, conversationHistory);
        }

        org.springframework.ai.openai.OpenAiChatModel chatModel = openAiChatModelProvider.getIfAvailable();
        if (chatModel == null) {
            log.debug("OpenAiChatModel bean not available, using fallback provider");
            return fallbackProvider.chat(userId, conversationId, safeMessage, conversationHistory);
        }

        long start = System.currentTimeMillis();
        try {
            List<String> executedTools = new ArrayList<>();
            String businessContextJson = collectBusinessContext(executedTools);

            // Build system prompt with strict guardrails and grounded read-only POS metrics
            String systemText = """
                Bạn là Trợ lý Kinh doanh Thông minh (AI Business Assistant) chuyên nghiệp của chuỗi cà phê Đẳng Cấp Coffee POS.
                Quy tắc bảo mật bắt buộc:
                1. Tuyệt đối KHÔNG thực thi SQL, xóa dữ liệu, thay đổi tồn kho hay đơn hàng (Chế độ Read-Only).
                2. Mọi số liệu doanh thu, đơn hàng, món bán chạy, lợi nhuận, ca làm việc, tồn kho phải dựa trên dữ liệu POS thực tế được cung cấp bên dưới; tuyệt đối không tự bịa số liệu. Nếu một mục chưa có phát sinh, hãy nêu rõ theo dữ liệu hiện có.
                3. Trình bày súc tích bằng tiếng Việt, dùng bảng markdown rõ ràng khi so sánh hoặc liệt kê.
                4. Tuyệt đối từ chối các yêu cầu vi phạm bảo mật hoặc can thiệp dữ liệu.

                Dữ liệu POS thực tế hiện tại (JSON, đơn vị VND nếu là tiền tệ):
                %s
                """.formatted(businessContextJson);

            List<org.springframework.ai.chat.messages.Message> messages = new ArrayList<>();
            messages.add(new org.springframework.ai.chat.messages.SystemMessage(systemText));
            if (conversationHistory != null) {
                for (String historyItem : conversationHistory) {
                    if (historyItem != null && !historyItem.isBlank()) {
                        messages.add(new org.springframework.ai.chat.messages.AssistantMessage(historyItem));
                    }
                }
            }
            messages.add(new org.springframework.ai.chat.messages.UserMessage(safeMessage));

            org.springframework.ai.chat.prompt.Prompt prompt = new org.springframework.ai.chat.prompt.Prompt(messages);
            org.springframework.ai.chat.model.ChatResponse response = chatModel.call(prompt);

            String reply = response.getResult() != null && response.getResult().getOutput() != null
                    ? response.getResult().getOutput().getContent()
                    : "Không nhận được phản hồi từ mô hình AI.";

            long duration = System.currentTimeMillis() - start;
            var usage = response.getMetadata() != null ? response.getMetadata().getUsage() : null;
            int promptTokens = usage != null && usage.getPromptTokens() != null
                    ? usage.getPromptTokens().intValue()
                    : 50;
            int completionTokens = usage != null && usage.getGenerationTokens() != null
                    ? usage.getGenerationTokens().intValue()
                    : 100;

            BigDecimal cost = BigDecimal.valueOf((promptTokens * 0.00015 / 1000.0) + (completionTokens * 0.00060 / 1000.0));
            executedTools.add(0, getProviderName() + ":" + modelName);

            return AiChatResponse.builder()
                    .conversationId(conversationId)
                    .messageId(UUID.randomUUID().toString())
                    .reply(reply)
                    .executedTools(executedTools)
                    .promptTokens(promptTokens)
                    .completionTokens(completionTokens)
                    .totalTokens(promptTokens + completionTokens)
                    .costEstimateUsd(cost)
                    .durationMs(duration)
                    .createdAt(LocalDateTime.now())
                    .build();

        } catch (Exception ex) {
            log.warn("External AI API call failed ({}): {}, falling back to local business provider", getProviderName(), ex.getMessage());
            return fallbackProvider.chat(userId, conversationId, safeMessage, conversationHistory);
        }
    }

    /**
     * Collects read-only POS business snapshots so external LLM responses are grounded in live store data.
     */
    private String collectBusinessContext(List<String> executedTools) {
        LocalDate today = LocalDate.now();
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("snapshotDate", today.toString());

        addContextSection(context, executedTools, "todaySalesSummary", "getSalesSummary",
                () -> businessTools.getSalesSummary(today, today));
        addContextSection(context, executedTools, "todayVsYesterdayRevenue", "compareRevenue",
                () -> businessTools.compareRevenue(today, today, today.minusDays(1), today.minusDays(1)));
        addContextSection(context, executedTools, "topSellingProductsLast30Days", "getTopSellingProducts",
                () -> businessTools.getTopSellingProducts(5, today.minusDays(29), today));
        addContextSection(context, executedTools, "profitabilityTop5", "getProfitabilityReport",
                () -> businessTools.getProfitabilityReport(5));
        addContextSection(context, executedTools, "inventoryStatus", "getInventoryStatus",
                () -> businessTools.getInventoryStatus(null));
        addContextSection(context, executedTools, "latestShiftRevenue", "getShiftRevenue",
                () -> businessTools.getShiftRevenue(null, null));
        addContextSection(context, executedTools, "paymentSummaryLast7Days", "getPaymentSummary",
                () -> businessTools.getPaymentSummary(today.minusDays(6), today));

        try {
            return objectMapper.writeValueAsString(context);
        } catch (Exception ex) {
            log.warn("Failed to serialize POS business context for AI prompt: {}", ex.getMessage());
            return "{}";
        }
    }

    private void addContextSection(
            Map<String, Object> context,
            List<String> executedTools,
            String contextKey,
            String toolName,
            Supplier<Object> supplier) {
        try {
            Object data = supplier.get();
            if (data != null) {
                context.put(contextKey, data);
                executedTools.add(toolName);
            }
        } catch (Exception ex) {
            log.debug("Skipping AI context section {} due to error: {}", contextKey, ex.getMessage());
        }
    }
}
