package com.possystem.backend.importorder.util;

import com.possystem.backend.common.exception.AppException;
import com.possystem.backend.common.exception.ErrorCode;
import com.possystem.backend.importorder.entity.ImportOrder;
import com.possystem.backend.importorder.entity.ImportOrderDetail;
import com.possystem.backend.supplier.entity.Supplier;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Tiện ích kết xuất danh sách phiếu nhập kho sang định dạng Excel (Apache POI).
 * Tách biệt hoàn toàn các thư viện I/O nhị phân cấp thấp khỏi Service nhập hàng (DIP / SRP).
 */
public final class ImportOrderExcelExporter {

    private ImportOrderExcelExporter() {
    }

    /**
     * Mitigates CWE-1236 (CSV/Spreadsheet formula injection) if exported .xlsx cells are re-saved as CSV.
     */
    private static String safeCell(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        char first = raw.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + raw;
        }
        return raw;
    }

    public static ByteArrayInputStream exportToExcel(List<ImportOrder> orders) {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Import Orders");

            Row header = sheet.createRow(0);
            String[] columns = {
                    "Mã phiếu",
                    "Nhà cung cấp",
                    "Ngày tạo",
                    "Cập nhật lần cuối",
                    "Trạng thái",
                    "SL Đặt",
                    "SL Thực nhận",
                    "SL Đã vào kho",
                    "Tiền đặt (VNĐ)",
                    "Giá trị thực nhập (VNĐ)",
                    "Ghi chú"
            };
            for (int i = 0; i < columns.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(columns[i]);
            }

            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            int rowIdx = 1;
            for (ImportOrder order : orders) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(safeCell(order.getId()));
                row.createCell(1).setCellValue(safeCell(order.getSupplier() != null ? order.getSupplier().getName() : ""));
                row.createCell(2).setCellValue(order.getImportDate() != null ? order.getImportDate().format(formatter) : "");
                row.createCell(3).setCellValue(order.getImportUpdateDate() != null ? order.getImportUpdateDate().format(formatter) : "");
                row.createCell(4).setCellValue(order.getStatus() != null ? order.getStatus().name() : "");
                row.createCell(5).setCellValue(order.getTotalQuantity());
                row.createCell(6).setCellValue(order.getTotalReceivedQuantity());
                row.createCell(7).setCellValue(order.getTotalConfirmedQuantity());
                row.createCell(8).setCellValue(order.getTotalPrice() != null ? order.getTotalPrice().doubleValue() : 0.0);
                row.createCell(9).setCellValue(order.getActualTotalPrice() != null ? order.getActualTotalPrice().doubleValue() : 0.0);
                row.createCell(10).setCellValue(safeCell(order.getNote()));
            }

            for (int i = 0; i < columns.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(out);
            return new ByteArrayInputStream(out.toByteArray());
        } catch (IOException e) {
            throw new AppException(ErrorCode.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Kết xuất chi tiết 1 phiếu đặt hàng gửi cho nhà cung cấp (Purchase Order).
     */
    public static ByteArrayInputStream exportSinglePurchaseOrderToExcel(ImportOrder order) {
        if (order == null) {
            throw new AppException(ErrorCode.IMPORT_ORDER_NOT_FOUND);
        }
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Don Dat Hang");
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

            org.apache.poi.ss.usermodel.CellStyle boldStyle = workbook.createCellStyle();
            Font boldFont = workbook.createFont();
            boldFont.setBold(true);
            boldStyle.setFont(boldFont);

            Row titleRow = sheet.createRow(0);
            Cell titleCell = titleRow.createCell(0);
            titleCell.setCellValue("ĐƠN ĐẶT HÀNG NHẬP KHO (PURCHASE ORDER)");
            titleCell.setCellStyle(boldStyle);

            Supplier supplier = order.getSupplier();
            sheet.createRow(1).createCell(0).setCellValue(safeCell("Mã phiếu: " + (order.getId() != null ? order.getId() : "")));
            sheet.createRow(2).createCell(0).setCellValue(safeCell("Nhà cung cấp: " + (supplier != null ? supplier.getName() : "")
                    + (supplier != null && supplier.getPhone() != null ? " - ĐT: " + supplier.getPhone() : "")));
            sheet.createRow(3).createCell(0).setCellValue("Ngày tạo: "
                    + (order.getImportDate() != null ? order.getImportDate().format(formatter) : ""));
            sheet.createRow(4).createCell(0).setCellValue(safeCell("Ghi chú: " + (order.getNote() != null ? order.getNote() : "")));

            String[] columns = {
                    "STT", "Mã SP", "Tên mặt hàng", "ĐVT", "SL Đặt", "Đơn giá (VNĐ)", "Thành tiền (VNĐ)"
            };
            Row header = sheet.createRow(6);
            for (int i = 0; i < columns.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(columns[i]);
                cell.setCellStyle(boldStyle);
            }

            int rowIdx = 7;
            int stt = 1;
            if (order.getImportDetails() != null) {
                for (ImportOrderDetail detail : order.getImportDetails()) {
                    Row row = sheet.createRow(rowIdx++);
                    BigDecimal unitPrice = detail.getImportPrice() != null ? detail.getImportPrice() : BigDecimal.ZERO;
                    BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(detail.getQuantity()));
                    row.createCell(0).setCellValue(stt++);
                    row.createCell(1).setCellValue(safeCell(detail.getProduct() != null ? detail.getProduct().getProductCode() : ""));
                    row.createCell(2).setCellValue(safeCell(detail.getProduct() != null ? detail.getProduct().getName() : ""));
                    row.createCell(3).setCellValue(safeCell(detail.getProduct() != null ? detail.getProduct().getUnit() : ""));
                    row.createCell(4).setCellValue(detail.getQuantity());
                    row.createCell(5).setCellValue(unitPrice.doubleValue());
                    row.createCell(6).setCellValue(lineTotal.doubleValue());
                }
            }

            Row totalRow = sheet.createRow(rowIdx);
            Cell totalLabel = totalRow.createCell(2);
            totalLabel.setCellValue("TỔNG CỘNG");
            totalLabel.setCellStyle(boldStyle);
            Cell totalQtyCell = totalRow.createCell(4);
            totalQtyCell.setCellValue(order.getTotalQuantity());
            totalQtyCell.setCellStyle(boldStyle);
            Cell totalPriceCell = totalRow.createCell(6);
            totalPriceCell.setCellValue(order.getTotalPrice() != null ? order.getTotalPrice().doubleValue() : 0.0);
            totalPriceCell.setCellStyle(boldStyle);

            for (int i = 0; i < columns.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(out);
            return new ByteArrayInputStream(out.toByteArray());
        } catch (IOException e) {
            throw new AppException(ErrorCode.INTERNAL_SERVER_ERROR);
        }
    }
}
