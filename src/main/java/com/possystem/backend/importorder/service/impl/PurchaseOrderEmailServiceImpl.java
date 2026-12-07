package com.possystem.backend.importorder.service.impl;

import com.possystem.backend.importorder.entity.ImportOrder;
import com.possystem.backend.importorder.entity.ImportOrderDetail;
import com.possystem.backend.importorder.service.PurchaseOrderEmailService;
import com.possystem.backend.importorder.util.ImportOrderExcelExporter;
import com.possystem.backend.supplier.entity.Supplier;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class PurchaseOrderEmailServiceImpl implements PurchaseOrderEmailService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    @Value("${spring.mail.username:}")
    private String fromEmail;

    @Override
    public void sendPurchaseOrderEmail(ImportOrder order) {
        if (order == null) {
            throw new IllegalArgumentException("Đơn nhập hàng không hợp lệ.");
        }
        Supplier supplier = order.getSupplier();
        if (supplier == null || supplier.getEmail() == null || supplier.getEmail().isBlank()) {
            throw new IllegalStateException("Nhà cung cấp chưa có địa chỉ email. Vui lòng cập nhật email NCC hoặc bỏ chọn gửi email.");
        }

        JavaMailSender mailSender = mailSenderProvider != null ? mailSenderProvider.getIfAvailable() : null;
        if (mailSender == null || fromEmail == null || fromEmail.isBlank()) {
            throw new IllegalStateException("Hệ thống chưa cấu hình tài khoản gửi email (MAIL_USERNAME).");
        }

        try {
            ByteArrayInputStream excelStream = ImportOrderExcelExporter.exportSinglePurchaseOrderToExcel(order);
            byte[] excelBytes = excelStream.readAllBytes();
            String shortId = order.getId() != null && order.getId().length() > 8
                    ? order.getId().substring(0, 8).toUpperCase()
                    : String.valueOf(order.getId());

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, StandardCharsets.UTF_8.name());
            helper.setFrom(fromEmail);
            helper.setTo(supplier.getEmail().trim());
            helper.setSubject("[POS System] Đơn đặt hàng nhập kho #" + shortId + " - " + supplier.getName());
            helper.setText(buildEmailHtmlBody(order, supplier, shortId), true);
            helper.addAttachment("DonDatHang-" + shortId + ".xlsx", new ByteArrayResource(excelBytes));

            mailSender.send(mimeMessage);
            log.info("Sent purchase order email {} to supplier {} ({})",
                    order.getId(), supplier.getName(), supplier.getEmail());
        } catch (Exception e) {
            log.error("Failed to send purchase order email for order {} to {}: {}",
                    order.getId(), supplier.getEmail(), e.getMessage(), e);
            throw new IllegalStateException("Không thể gửi email đặt hàng tới " + supplier.getEmail() + ": " + e.getMessage(), e);
        }
    }

    private String buildEmailHtmlBody(ImportOrder order, Supplier supplier, String shortId) {
        NumberFormat nf = NumberFormat.getInstance(new Locale("vi", "VN"));
        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
        String orderDate = order.getImportDate() != null ? order.getImportDate().format(dtf) : "";

        StringBuilder rows = new StringBuilder();
        int idx = 1;
        if (order.getImportDetails() != null) {
            for (ImportOrderDetail detail : order.getImportDetails()) {
                BigDecimal unitPrice = detail.getImportPrice() != null ? detail.getImportPrice() : BigDecimal.ZERO;
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(detail.getQuantity()));
                String code = detail.getProduct() != null ? escapeHtml(detail.getProduct().getProductCode()) : "";
                String name = detail.getProduct() != null ? escapeHtml(detail.getProduct().getName()) : "";
                String unit = detail.getProduct() != null && detail.getProduct().getUnit() != null
                        ? escapeHtml(detail.getProduct().getUnit()) : "";

                rows.append("<tr>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;'>").append(idx++).append("</td>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;font-family:monospace;'>").append(code).append("</td>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;'>").append(name).append("</td>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;'>").append(unit).append("</td>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;text-align:right;font-weight:bold;'>").append(detail.getQuantity()).append("</td>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;text-align:right;'>").append(nf.format(unitPrice)).append(" đ</td>")
                        .append("<td style='padding:6px 10px;border:1px solid #ddd;text-align:right;'>").append(nf.format(lineTotal)).append(" đ</td>")
                        .append("</tr>");
            }
        }

        BigDecimal totalPrice = order.getTotalPrice() != null ? order.getTotalPrice() : BigDecimal.ZERO;
        return "<div style='font-family:Arial,sans-serif;color:#222;line-height:1.5;'>"
                + "<h2 style='color:#92400e;'>Đơn đặt hàng nhập kho #" + escapeHtml(shortId) + "</h2>"
                + "<p>Kính gửi <strong>" + escapeHtml(supplier.getName()) + "</strong>,</p>"
                + "<p>Cửa hàng gửi quý nhà cung cấp đơn đặt hàng nhập kho ngày <strong>" + escapeHtml(orderDate) + "</strong> với chi tiết dưới đây (và file Excel đính kèm):</p>"
                + "<table style='border-collapse:collapse;width:100%;max-width:760px;font-size:13px;'>"
                + "<thead><tr style='background:#f5f5f4;'>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:left;'>STT</th>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:left;'>Mã SP</th>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:left;'>Mặt hàng</th>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:left;'>ĐVT</th>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:right;'>SL đặt</th>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:right;'>Đơn giá</th>"
                + "<th style='padding:8px 10px;border:1px solid #ddd;text-align:right;'>Thành tiền</th>"
                + "</tr></thead>"
                + "<tbody>" + rows + "</tbody>"
                + "<tfoot><tr style='background:#fafaf9;font-weight:bold;'>"
                + "<td colspan='4' style='padding:8px 10px;border:1px solid #ddd;'>Tổng cộng</td>"
                + "<td style='padding:8px 10px;border:1px solid #ddd;text-align:right;'>" + order.getTotalQuantity() + "</td>"
                + "<td style='padding:8px 10px;border:1px solid #ddd;'></td>"
                + "<td style='padding:8px 10px;border:1px solid #ddd;text-align:right;color:#047857;'>" + nf.format(totalPrice) + " đ</td>"
                + "</tr></tfoot>"
                + "</table>"
                + (order.getNote() != null && !order.getNote().isBlank()
                ? "<p style='margin-top:12px;'><strong>Ghi chú:</strong> " + escapeHtml(order.getNote()) + "</p>"
                : "")
                + "<p style='margin-top:16px;color:#555;font-size:12px;'>Vui lòng xác nhận lịch giao hàng khi nhận được đơn. Trân trọng cảm ơn!</p>"
                + "</div>";
    }

    private String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
