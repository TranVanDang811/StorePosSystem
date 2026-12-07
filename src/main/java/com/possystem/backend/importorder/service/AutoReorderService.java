package com.possystem.backend.importorder.service;

import com.possystem.backend.importorder.dto.AutoReorderRunResponse;
import com.possystem.backend.importorder.dto.AutoReorderSuggestionResponse;

import java.util.List;

public interface AutoReorderService {

    /**
     * Xem trước toàn bộ mặt hàng bật tự động nhập hàng đang có tồn hiệu dụng <= ngưỡng đặt lại.
     */
    List<AutoReorderSuggestionResponse> previewAutoReorderSuggestions();

    /**
     * Quét tất cả mặt hàng đủ điều kiện và tự động tạo/gộp phiếu nhập nháp (DRAFT) theo từng nhà cung cấp.
     */
    AutoReorderRunResponse executeAutoReorderForAll(boolean triggerNotification);

    /**
     * Kiểm tra và tạo/gộp phiếu nhập nháp nếu một mặt hàng cụ thể vừa chạm ngưỡng tồn kho.
     */
    AutoReorderRunResponse executeAutoReorderForProduct(String productId);
}
