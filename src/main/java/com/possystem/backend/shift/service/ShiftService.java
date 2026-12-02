package com.possystem.backend.shift.service;

import com.possystem.backend.shift.dto.*;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;

public interface ShiftService {

    ShiftResponse openShift(OpenShiftRequest request);

    ShiftResponse closeShift(CloseShiftRequest request);

    ShiftResponse getCurrentShift();
    ShiftResponse getCurrentShift(String terminalId);
    ShiftClosingReportResponse getShiftReport();
    ShiftClosingReportResponse getShiftReport(String terminalId);
    Page<ShiftClosingReportResponse> getShiftHistory(ShiftHistoryQueryRequest request);
    ShiftHistorySummaryResponse getShiftHistorySummary(String terminalId, String fromDate, String toDate);
    ShiftClosingReportResponse getShiftDetail(String shiftIdOrCode);
    ResponseEntity<String> exportShiftReportHtml(String shiftCode);
}