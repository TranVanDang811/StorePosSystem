package com.possystem.backend.importorder.controller;

import com.possystem.backend.common.enums.ImportStatus;
import com.possystem.backend.common.response.ApiResponse;
import com.possystem.backend.importorder.dto.*;
import com.possystem.backend.importorder.service.AutoReorderService;
import com.possystem.backend.importorder.service.ImportOrderService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/import-orders")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Tag(name = "Import Orders", description = "APIs for managing import orders (warehouse receipts)")
public class ImportOrderController {
        ImportOrderService importOrderService;
        AutoReorderService autoReorderService;

        @Operation(summary = "Preview low-stock items eligible for auto-reorder", description = "Inspect active auto-reorder products whose effective stock is at or below minStock.")
        @GetMapping("/auto-reorder/preview")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ApiResponse<List<AutoReorderSuggestionResponse>> previewAutoReorder() {
                return ApiResponse.<List<AutoReorderSuggestionResponse>>builder()
                                .result(autoReorderService.previewAutoReorderSuggestions())
                                .build();
        }

        @Operation(summary = "Run auto-reorder now", description = "Scan all auto-reorder products and generate/update per-supplier DRAFT import orders.")
        @PostMapping("/auto-reorder/run")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ApiResponse<AutoReorderRunResponse> runAutoReorder() {
                return ApiResponse.<AutoReorderRunResponse>builder()
                                .result(autoReorderService.executeAutoReorderForAll(true))
                                .message("Auto-reorder check completed")
                                .build();
        }

        @Operation(summary = "Approve DRAFT import order and optionally email PO Excel to supplier")
        @PutMapping("/{id}/approve-send")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ApiResponse<ImportOrderResponse> approveAndSend(
                        @PathVariable String id,
                        @RequestParam(defaultValue = "false") boolean sendEmail) {
                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.approveAndSendImportOrder(id, sendEmail))
                                .message(sendEmail
                                                ? "Đã duyệt phiếu và gửi email đặt hàng tới nhà cung cấp"
                                                : "Đã duyệt đơn đặt hàng và chuyển sang trạng thái Đang nhận hàng")
                                .build();
        }

        // Create new receipt
        @Operation(summary = "Create new import order", description = "Create a new import order with detailed product items.")
        @PostMapping
        @ResponseStatus(HttpStatus.CREATED)
        ApiResponse<ImportOrderResponse> createImportOrder(@RequestBody @Valid ImportOrderCreateRequest request) {
                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.createImportOrder(request))
                                .build();
        }

        @Operation(summary = "Update import order", description = "Update import order details (only allowed if status is DRAFT).")
        @PutMapping("/{orderId}")
        ApiResponse<ImportOrderResponse> updateImportOrder(
                        @PathVariable String orderId,
                        @RequestBody @Valid ImportOrderUpdateRequest request) {
                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.updateImportOrder(orderId, request))
                                .build();
        }

        @Operation(summary = "Get import statistics", description = "Get total import amount and quantities within a specific date range.")
        @GetMapping("/statistics")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        ApiResponse<ImportOrderStatisticResponse> getImportStatistics(
                        @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
                return ApiResponse.<ImportOrderStatisticResponse>builder()
                                .result(importOrderService.getStatistics(from, to))
                                .build();
        }

        @Operation(summary = "Get import orders summary", description = "Get global KPI counts and confirmed totals across all import orders.")
        @GetMapping("/summary")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        ApiResponse<ImportOrderSummaryResponse> getImportSummary() {
                return ApiResponse.success(importOrderService.getSummary());
        }

        @Operation(summary = "Mark all items in an import order as fully received")
        @PutMapping("/{id}/receive-all")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ApiResponse<ImportOrderResponse> receiveAll(@PathVariable String id) {
                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.receiveAllDetails(id))
                                .message("Marked all import order items as received")
                                .build();
        }

        @Operation(summary = "Confirm and finalize import order", description = "Finalize import receipt, increment warehouse stock, and update moving average cost.")
        @PutMapping("/{id}/confirm-finalize")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ApiResponse<ImportOrderResponse> confirmAndFinalize(
                        @PathVariable String id,
                        @RequestParam(defaultValue = "false") boolean receiveAll) {

                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.confirmAndFinalize(id, receiveAll))
                                .message("Import order confirmed and finalized successfully")
                                .build();
        }

        @Operation(summary = "Cancel import order", description = "Cancel an import order (only allowed if not fully imported).")
        @PutMapping("/{id}/cancel")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ApiResponse<ImportOrderResponse> cancelImportOrder(
                        @PathVariable String id) {

                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.cancelImportOrder(id))
                                .message("Import order cancelled successfully")
                                .build();
        }

        @Operation(summary = "Get list of import orders", description = "Retrieve paginated list of import orders with optional filters by supplier name, status, scope (PENDING or CONFIRMED), and date sorting.")
        @GetMapping
        public ApiResponse<Page<ImportOrderResponse>> getImportOrders(
                        @RequestParam(defaultValue = "1") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(required = false) String scope,
                        @RequestParam(required = false) String supplierName,
                        @RequestParam(required = false) ImportStatus status,
                        @RequestParam(required = false) String sortByImportDate,

                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,

                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {

                Page<ImportOrderResponse> orders = importOrderService.getImportOrders(
                                scope,
                                status != null ? status.name() : null,
                                sortByImportDate,
                                supplierName,
                                fromDate,
                                toDate,
                                Math.max(0, page - 1),
                                size);

                return ApiResponse.<Page<ImportOrderResponse>>builder()
                                .result(orders)
                                .build();
        }

        @Operation(summary = "Cập nhật số lượng thực nhận cho một dòng chi tiết")
        @PatchMapping("/{orderId}/receive-detail/{detailId}")
        ApiResponse<ImportOrderResponse> updateReceivedQuantity(
                        @PathVariable String orderId,
                        @PathVariable String detailId,
                        @RequestParam int receivedQuantity) {

                return ApiResponse.success(
                                importOrderService.receiveImportOrderDetail(orderId, detailId, receivedQuantity));
        }

        @GetMapping("/{orderId}/details")
        @Operation(summary = "Get import order details with pagination")
        public ApiResponse<Page<ImportOrderDetailResponse>> getDetails(
                        @PathVariable String orderId,
                        @RequestParam(defaultValue = "1") int page,
                        @RequestParam(defaultValue = "5") int size) {

                return ApiResponse.<Page<ImportOrderDetailResponse>>builder()
                                .result(
                                                importOrderService.getImportOrderDetails(
                                                                orderId,
                                                                Math.max(0, page - 1),
                                                                size))
                                .build();
        }

        @GetMapping("/{orderId}/details/{detailId}")
        public ApiResponse<ImportOrderDetailResponse> getDetail(
                        @PathVariable String orderId,
                        @PathVariable String detailId) {

                return ApiResponse.success(
                                importOrderService.getImportOrderDetail(orderId, detailId));
        }

        // --------------
        @Operation(summary = "Export import orders to Excel", description = "Export all or scoped import orders into an Excel (.xlsx) file.")
        @GetMapping("/export")
        public ResponseEntity<InputStreamResource> exportImportOrdersToExcel(
                        @RequestParam(required = false) String scope) {
                ByteArrayInputStream in = importOrderService.exportImportOrdersToExcel(scope);

                HttpHeaders headers = new HttpHeaders();
                headers.add("Content-Disposition", "attachment; filename=import-orders.xlsx");

                return ResponseEntity.ok()
                                .headers(headers)
                                .contentType(MediaType.parseMediaType(
                                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                                .body(new InputStreamResource(in));
        }

        @Operation(summary = "Export single purchase order to Excel", description = "Export one import order with itemized product details into an Excel (.xlsx) Purchase Order file.")
        @GetMapping("/{id}/export-po")
        @PreAuthorize("hasRole('ADMIN') or hasRole('MANAGE')")
        public ResponseEntity<InputStreamResource> exportSinglePurchaseOrder(@PathVariable String id) {
                ByteArrayInputStream in = importOrderService.exportPurchaseOrderToExcel(id);
                String rawShort = id != null && id.length() > 8 ? id.substring(0, 8).toUpperCase() : String.valueOf(id);
                String shortId = rawShort.replaceAll("[^A-Za-z0-9_-]", "");
                if (shortId.isEmpty()) {
                        shortId = "ORDER";
                }

                HttpHeaders headers = new HttpHeaders();
                headers.add("Content-Disposition", "attachment; filename=purchase-order-" + shortId + ".xlsx");

                return ResponseEntity.ok()
                                .headers(headers)
                                .contentType(MediaType.parseMediaType(
                                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                                .body(new InputStreamResource(in));
        }

        @Operation(summary = "Get import order by ID", description = "Retrieve detailed information about a specific import order.")
        // Get entry details by ID
        @GetMapping("/{id}")
        public ApiResponse<ImportOrderResponse> getById(@PathVariable String id) {
                return ApiResponse.<ImportOrderResponse>builder()
                                .result(importOrderService.getById(id))
                                .build();
        }

        @Operation(summary = "Delete import order", description = "Delete an import order (only allowed if it has not been confirmed).")
        @DeleteMapping("/{orderId}")
        public ApiResponse<Void> deleteImportOrder(@PathVariable String orderId) {
                importOrderService.deleteImportOrder(orderId);
                return ApiResponse.<Void>builder()
                                .message("Delete import order successfully")
                                .build();
        }

}
