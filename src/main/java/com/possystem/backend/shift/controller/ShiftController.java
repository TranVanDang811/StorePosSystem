package com.possystem.backend.shift.controller;

import com.possystem.backend.shift.dto.*;
import com.possystem.backend.shift.service.ShiftService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.possystem.backend.common.response.ApiResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/shifts")
@RequiredArgsConstructor
public class ShiftController {

    private final ShiftService shiftService;

    @PostMapping("/open")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ShiftResponse> openShift(@RequestBody @Valid OpenShiftRequest request) {
        return ApiResponse.<ShiftResponse>builder()
                .result(shiftService.openShift(request))
                .build();
    }

    @PostMapping("/close")
    public ApiResponse<ShiftResponse> closeShift(@RequestBody @Valid CloseShiftRequest request) {
        return ApiResponse.<ShiftResponse>builder()
                .result(shiftService.closeShift(request))
                .build();
    }

    @GetMapping("/current")
    public ApiResponse<ShiftResponse> getCurrentShift(@RequestParam(required = false) String terminalId) {
        return ApiResponse.<ShiftResponse>builder()
                .result(shiftService.getCurrentShift(terminalId))
                .build();
    }

    @GetMapping("/report")
    public ApiResponse<ShiftClosingReportResponse> getShiftReport(@RequestParam(required = false) String terminalId) {
        return ApiResponse.<ShiftClosingReportResponse>builder()
                .result(shiftService.getShiftReport(terminalId))
                .build();
    }

    @GetMapping("/history")
    public ApiResponse<Page<ShiftClosingReportResponse>> getShiftHistory(@ModelAttribute ShiftHistoryQueryRequest request) {
        return ApiResponse.<Page<ShiftClosingReportResponse>>builder()
                .result(shiftService.getShiftHistory(request))
                .build();
    }

    @GetMapping("/history/summary")
    public ApiResponse<ShiftHistorySummaryResponse> getShiftHistorySummary(
            @RequestParam(required = false) String terminalId,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate) {
        return ApiResponse.<ShiftHistorySummaryResponse>builder()
                .result(shiftService.getShiftHistorySummary(terminalId, fromDate, toDate))
                .build();
    }

    @GetMapping("/detail/{shiftCode}")
    public ApiResponse<ShiftClosingReportResponse> getShiftDetail(@PathVariable String shiftCode) {
        return ApiResponse.<ShiftClosingReportResponse>builder()
                .result(shiftService.getShiftDetail(shiftCode))
                .build();
    }

    @GetMapping("/export/{shiftCode}")
    public ResponseEntity<String> exportShiftReportHtml(@PathVariable String shiftCode) {
        return shiftService.exportShiftReportHtml(shiftCode);
    }
}