package com.possystem.backend.payment.util;

import com.possystem.backend.common.util.CurrencyUtils;
import com.possystem.backend.order.dto.OrderDetailResponse;
import com.possystem.backend.order.dto.OrderResponse;
import com.possystem.backend.payment.dto.PaymentResponse;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;

/**
 * Tiện ích kết xuất mẫu in nhiệt (Thermal Print HTML Receipt) cho hóa đơn bán hàng.
 * Tách biệt hoàn toàn tầng trình diễn giao diện (Presentation) khỏi dịch vụ thanh toán cốt lõi (SRP).
 */
public final class ThermalReceiptRenderer {

    private ThermalReceiptRenderer() {
    }

    private static String esc(String raw) {
        return raw == null ? "" : HtmlUtils.htmlEscape(raw, "UTF-8");
    }

    public static String render(PaymentResponse payment, OrderResponse order, String username) {
        StringBuilder items = new StringBuilder();

        for (OrderDetailResponse item : order.getOrderDetails()) {
            BigDecimal unitPrice = item.getPrice() != null ? item.getPrice() : BigDecimal.ZERO;
            int qty = item.getQuantity() != null ? item.getQuantity() : 1;
            BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(qty));
            String noteHtml = (item.getNote() != null && !item.getNote().isBlank())
                    ? "<div class=\"small\" style=\"color:#444;font-style:italic;\">* " + esc(item.getNote().trim()) + "</div>"
                    : "";

            items.append("""
                    <div class="item">
                        <div class="name">%s</div>
                        %s
                        <div class="line small">
                            <span>%dx%s</span>
                            <span>%s</span>
                        </div>
                    </div>
                    """.formatted(
                    esc(item.getName()),
                    noteHtml,
                    qty,
                    CurrencyUtils.formatShort(unitPrice),
                    CurrencyUtils.formatShort(subtotal)));
        }

        BigDecimal orderDiscount = order.getDiscountAmount() != null ? order.getDiscountAmount() : BigDecimal.ZERO;
        BigDecimal pointDiscount = payment.getPointDiscount() != null ? payment.getPointDiscount() : BigDecimal.ZERO;
        BigDecimal totalDiscount = orderDiscount.add(pointDiscount);
        String terminalLabel = esc(formatTerminalLabel(
                payment.getTerminalId() != null ? payment.getTerminalId() : order.getTerminalId()));
        String customerDisplay = esc(formatCustomerDisplay(payment.getFullName(), payment.getUserPhone()));
        String loyaltySection = buildLoyaltyHtml(payment);
        String safeOrderCode = esc(order.getOrderCode() != null ? order.getOrderCode() : "-");
        String safeTxnId = esc(payment.getTransactionId() != null ? payment.getTransactionId() : "-");
        String safeMethod = esc(payment.getMethod() != null ? payment.getMethod().name() : "CASH");
        String safeUsername = esc(username != null ? username : "Staff");

        return """
                <html>
                <head>
                    <style>
                        body {
                            font-family: monospace;
                            width: 80mm;
                            margin: 0;
                            padding: 10px;
                            font-size: 13px;
                        }
                        .center { text-align: center; }
                        .line { display: flex; justify-content: space-between; }
                        .small { font-size: 12px; }
                        .name { font-weight: 500; }
                        hr { border-top: 1px dashed black; margin: 6px 0; }
                        .total { font-weight: bold; font-size: 15px; }
                        .section { margin-top: 5px; }
                        .footer { text-align: right; font-size: 12px; margin-top: 10px; }
                    </style>
                </head>
                <body>
                    <div class="center">
                        <h3>DANG CAP STORE</h3>
                        <div>Hotline: 0123 456 789</div>
                        <div style="font-weight:bold; margin-top:2px;">Quay: %s</div>
                        <div>--------------------------</div>
                    </div>

                    <div class="section small">
                        <div>Order: %s</div>
                        <div>Date: %s</div>
                        <div>Customer: %s</div>
                    </div>

                    <hr/>
                    %s
                    <hr/>

                    <div class="line"><span>Total</span><span>%s</span></div>
                    <div class="line"><span>Discount</span><span>-%s</span></div>
                    <div class="line total"><span>Final</span><span>%s</span></div>
                    %s

                    <hr/>

                    <div class="line"><span>Method</span><span>%s</span></div>
                    <div class="line"><span>Received</span><span>%s</span></div>
                    <div class="line"><span>Change</span><span>%s</span></div>

                    <hr/>

                    <div class="footer">
                        Txn: %s <br/>
                        POS: %s | Staff: %s
                    </div>

                    <hr/>

                    <div class="center small">
                        Thank you <br/>
                        See you again!
                    </div>
                </body>
                </html>
                """.formatted(
                terminalLabel,
                safeOrderCode,
                payment.getPaymentDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")),
                customerDisplay,
                items.toString(),
                CurrencyUtils.formatShort(order.getTotalPrice()),
                CurrencyUtils.formatShort(totalDiscount),
                CurrencyUtils.formatShort(payment.getAmount()),
                loyaltySection,
                safeMethod,
                CurrencyUtils.formatShort(payment.getCashReceived()),
                CurrencyUtils.formatShort(payment.getChangeAmount()),
                safeTxnId,
                terminalLabel,
                safeUsername);
    }

    private static String formatCustomerDisplay(String fullName, String phone) {
        String name = (fullName != null && !fullName.isBlank()) ? fullName.trim() : "Khách vãng lai";
        String maskedPhone = maskPhone(phone);
        if (maskedPhone.isEmpty()) {
            return name;
        }
        return name + " (" + maskedPhone + ")";
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return "";
        }
        String clean = phone.trim();
        if (clean.length() >= 7) {
            return clean.substring(0, 4) + "***" + clean.substring(clean.length() - 3);
        }
        if (clean.length() > 3) {
            return "***" + clean.substring(clean.length() - 3);
        }
        return "***";
    }

    private static String buildLoyaltyHtml(PaymentResponse payment) {
        int used = payment.getUsedPoints() != null ? payment.getUsedPoints() : 0;
        int earned = payment.getEarnedPoints() != null ? payment.getEarnedPoints() : 0;
        if (used <= 0 && earned <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (used > 0) {
            sb.append("<div class=\"line small\"><span>Diem da dung</span><span>-")
                    .append(used)
                    .append(" diem</span></div>");
        }
        if (earned > 0) {
            sb.append("<div class=\"line small\"><span>Diem tich luy</span><span>+")
                    .append(earned)
                    .append(" diem</span></div>");
        }
        return sb.toString();
    }

    private static String formatTerminalLabel(String terminalId) {
        if (terminalId == null || terminalId.isBlank()) {
            return "POS 1";
        }
        String upper = terminalId.trim().toUpperCase(java.util.Locale.ROOT);
        if (upper.equals("POS_1") || upper.equals("POS1")) return "POS 1";
        if (upper.equals("POS_2") || upper.equals("POS2")) return "POS 2";
        return upper;
    }
}
