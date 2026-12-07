package com.possystem.backend.importorder.service;

import com.possystem.backend.importorder.entity.ImportOrder;

public interface PurchaseOrderEmailService {

    /**
     * Gửi email đơn đặt hàng nhập kho (kèm file Excel bảng kê chi tiết) tới email của nhà cung cấp.
     */
    void sendPurchaseOrderEmail(ImportOrder order);
}
