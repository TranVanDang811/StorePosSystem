-- =====================================================================
-- ĐẲNG CẤP COFFEE - SEED DATA CATALOG (50 MÓN MENU & NGUYÊN LIỆU)
-- Chuẩn hóa mã sản phẩm 6 số:
--   - Nguyên liệu (cat-99): tiền tố 99 (990001 - 990012)
--   - Cà Phê (cat-11): tiền tố 11 (110001 - 110011)
--   - Trà & Trái Cây (cat-12): tiền tố 12 (120001 - 120008)
--   - Trà Sữa (cat-13): tiền tố 13 (130001 - 130007)
--   - Đá Xay & Sinh Tố (cat-14): tiền tố 14 (140001 - 140006)
--   - Bánh & Đồ Ăn Nhẹ (cat-15): tiền tố 15 (150001 - 150006)
-- =====================================================================

-- 1. DANH MỤC SẢN PHẨM (6 NHÓM CÓ TIỀN TỐ 2 SỐ)
INSERT INTO category (id, name, description, prefix_code) VALUES
('cat-11', 'Cà Phê', 'Cà phê pha phin truyền thống và máy espresso chuẩn gu người Việt', '11')
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), prefix_code=VALUES(prefix_code);

INSERT INTO category (id, name, description, prefix_code) VALUES
('cat-12', 'Trà & Trái Cây', 'Trà thảo mộc, trà hoa quả tươi mát thanh nhiệt mát lạnh', '12')
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), prefix_code=VALUES(prefix_code);

INSERT INTO category (id, name, description, prefix_code) VALUES
('cat-13', 'Trà Sữa', 'Trà sữa đậm vị kem béo thơm ngon cùng đa dạng topping trân châu thạch', '13')
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), prefix_code=VALUES(prefix_code);

INSERT INTO category (id, name, description, prefix_code) VALUES
('cat-14', 'Đá Xay & Sinh Tố', 'Thức uống đá xay mát lạnh tuyết bông, sinh tố trái cây bổ dưỡng', '14')
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), prefix_code=VALUES(prefix_code);

INSERT INTO category (id, name, description, prefix_code) VALUES
('cat-15', 'Bánh & Đồ Ăn Nhẹ', 'Bánh ngọt châu Âu, bánh mì que giòn rụm và đồ ăn vặt nhâm nhi', '15')
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), prefix_code=VALUES(prefix_code);

INSERT INTO category (id, name, description, prefix_code) VALUES
('cat-99', 'INGREDIENT', 'Nguyên liệu pha chế thô, hạt cà phê, sữa, siro và vật tư tiêu hao', '99')
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), prefix_code=VALUES(prefix_code);

-- 2. NHÀ CUNG CẤP UY TÍN (5 NCC)
INSERT INTO supplier (id, name, phone, email, address) VALUES
('sup-01', 'NPP Cà Phê Cao Nguyên Buôn Ma Thuột', '0901234567', 'contact@caphecaonguyen.vn', 'Buôn Ma Thuột, Đắk Lắk')
ON DUPLICATE KEY UPDATE name=VALUES(name), phone=VALUES(phone), email=VALUES(email), address=VALUES(address);

INSERT INTO supplier (id, name, phone, email, address) VALUES
('sup-02', 'Công Ty Cổ Phần Sữa Dalat Milk', '02633848888', 'sales@dalatmilk.vn', 'Đơn Dương, Lâm Đồng')
ON DUPLICATE KEY UPDATE name=VALUES(name), phone=VALUES(phone), email=VALUES(email), address=VALUES(address);

INSERT INTO supplier (id, name, phone, email, address) VALUES
('sup-03', 'Công Ty TNHH Siro & Topping Monin Việt Nam', '02839998888', 'order@monin.vn', 'Quận 1, TP. Hồ Chí Minh')
ON DUPLICATE KEY UPDATE name=VALUES(name), phone=VALUES(phone), email=VALUES(email), address=VALUES(address);

INSERT INTO supplier (id, name, phone, email, address) VALUES
('sup-04', 'Tân Nhất Hương Bakery & Nguyên Liệu Làm Bánh', '02862903738', 'info@tannhathuong.com', 'Tân Bình, TP. Hồ Chí Minh')
ON DUPLICATE KEY UPDATE name=VALUES(name), phone=VALUES(phone), email=VALUES(email), address=VALUES(address);

INSERT INTO supplier (id, name, phone, email, address) VALUES
('sup-05', 'Công Ty Bao Bì & Vật Tư Quán POS Xanh', '0918765432', 'posxanh@baobi.vn', 'Cầu Giấy, Hà Nội')
ON DUPLICATE KEY UPDATE name=VALUES(name), phone=VALUES(phone), email=VALUES(email), address=VALUES(address);

-- 3. SẢN PHẨM (50 MÓN THEO QUY CHUẨN 6 CHỮ SỐ)
-- 3.1 Cà Phê (11 món: 110001 -> 110011)
INSERT INTO product (id, product_code, name, price, cost, unit, stock, status, image_url, category_id, supplier_id, version) VALUES
(UUID(), '110001', 'Cà Phê Đen Đá Phin', 25000, 6500, 'ly', 150, 'ACTIVE', 'https://images.unsplash.com/photo-1514432324607-a09d9b4aefdd?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110002', 'Cà Phê Sữa Đá Đẳng Cấp', 29000, 8000, 'ly', 200, 'ACTIVE', 'https://images.unsplash.com/photo-1517701550927-30cf4ba1dba5?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110003', 'Bạc Xỉu 3 Tầng Sữa Đá', 32000, 9000, 'ly', 120, 'ACTIVE', 'https://images.unsplash.com/photo-1572442388796-11668a67e53d?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110004', 'Cà Phê Muối Cố Đô', 35000, 9500, 'ly', 180, 'ACTIVE', 'https://images.unsplash.com/photo-1541167760496-1628856ab772?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110005', 'Cà Phê Trứng Hà Nội', 39000, 11000, 'ly', 60, 'ACTIVE', 'https://images.unsplash.com/photo-1509785307050-d4066910ec1e?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110006', 'Espresso Ý Single Shot', 30000, 7000, 'ly', 100, 'ACTIVE', 'https://images.unsplash.com/photo-1510591509098-f4fdc6d0ff04?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110007', 'Americano Đá Thanh Mát', 35000, 7500, 'ly', 110, 'ACTIVE', 'https://images.unsplash.com/photo-1551030173-122aabc4489c?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110008', 'Caffe Latte Nghệ Thuật', 45000, 12000, 'ly', 90, 'ACTIVE', 'https://images.unsplash.com/photo-1534778101976-62847782c213?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-02', 0),
(UUID(), '110009', 'Cappuccino Rắc Bột Quế', 45000, 12000, 'ly', 85, 'ACTIVE', 'https://images.unsplash.com/photo-1577968897966-3d4325b36b61?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-02', 0),
(UUID(), '110010', 'Cold Brew Cam Vàng Sả Tươi', 48000, 13500, 'ly', 70, 'ACTIVE', 'https://images.unsplash.com/photo-1517701604599-bb29b565090c?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-01', 0),
(UUID(), '110011', 'Caramel Macchiato Đá Tầng', 49000, 13500, 'ly', 75, 'ACTIVE', 'https://images.unsplash.com/photo-1485808191679-5f86510681a2?auto=format&fit=crop&w=600&q=80', 'cat-11', 'sup-02', 0)
ON DUPLICATE KEY UPDATE name=VALUES(name), price=VALUES(price), cost=VALUES(cost), stock=VALUES(stock), image_url=VALUES(image_url);

-- 3.2 Trà & Trái Cây (8 món: 120001 -> 120008)
INSERT INTO product (id, product_code, name, price, cost, unit, stock, status, image_url, category_id, supplier_id, version) VALUES
(UUID(), '120001', 'Trà Đào Cam Sả Thượng Hạng', 38000, 9000, 'ly', 160, 'ACTIVE', 'https://images.unsplash.com/photo-1556679343-c7306c1976bc?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0),
(UUID(), '120002', 'Trà Vải Hoa Hồng Quý Tộc', 42000, 10500, 'ly', 130, 'ACTIVE', 'https://images.unsplash.com/photo-1597481499750-3e6b22637e12?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0),
(UUID(), '120003', 'Trà Sen Vàng Macchiato', 45000, 11500, 'ly', 140, 'ACTIVE', 'https://images.unsplash.com/photo-1544787219-7f47ccb76574?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-02', 0),
(UUID(), '120004', 'Trà Oolong Dâu Tây Tươi', 45000, 11000, 'ly', 95, 'ACTIVE', 'https://images.unsplash.com/photo-1621263764928-df1444c5e859?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0),
(UUID(), '120005', 'Trà Ổi Hồng Chanh Leo', 39000, 9200, 'ly', 110, 'ACTIVE', 'https://images.unsplash.com/photo-1513558161293-cdaf765ed2fd?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0),
(UUID(), '120006', 'Trà Mãng Cầu Xiêm Tươi', 44000, 11000, 'ly', 90, 'ACTIVE', 'https://images.unsplash.com/photo-1546173159-315724a31696?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0),
(UUID(), '120007', 'Trà Nhãn Hạt Sen Thanh Nhiệt', 42000, 10000, 'ly', 105, 'ACTIVE', 'https://images.unsplash.com/photo-1563805042-7684c019e1cb?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0),
(UUID(), '120008', 'Trà Chanh Mật Ong Bạc Hà', 32000, 7500, 'ly', 150, 'ACTIVE', 'https://images.unsplash.com/photo-1513558161293-cdaf765ed2fd?auto=format&fit=crop&w=600&q=80', 'cat-12', 'sup-03', 0)
ON DUPLICATE KEY UPDATE name=VALUES(name), price=VALUES(price), cost=VALUES(cost), stock=VALUES(stock), image_url=VALUES(image_url);

-- 3.3 Trà Sữa (7 món: 130001 -> 130007)
INSERT INTO product (id, product_code, name, price, cost, unit, stock, status, image_url, category_id, supplier_id, version) VALUES
(UUID(), '130001', 'Sữa Tươi Trân Châu Đường Đen', 42000, 10000, 'ly', 220, 'ACTIVE', 'https://images.unsplash.com/photo-1558857563-b37cf5a9161a?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-02', 0),
(UUID(), '130002', 'Trà Sữa Oolong Nướng Kem Cheese', 45000, 11500, 'ly', 175, 'ACTIVE', 'https://images.unsplash.com/photo-1576092768241-dec231879fc3?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-03', 0),
(UUID(), '130003', 'Trà Sữa Lài Thạch Dừa Giòn', 39000, 9000, 'ly', 130, 'ACTIVE', 'https://images.unsplash.com/photo-1541658016709-82535e94bc69?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-02', 0),
(UUID(), '130004', 'Trà Sữa Matcha Uji Nhật Bản', 48000, 12800, 'ly', 90, 'ACTIVE', 'https://images.unsplash.com/photo-1536256263959-770b48d82b0a?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-03', 0),
(UUID(), '130005', 'Trà Sữa Khoai Môn Kem Trứng', 44000, 11500, 'ly', 115, 'ACTIVE', 'https://images.unsplash.com/photo-1563805042-7684c019e1cb?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-02', 0),
(UUID(), '130006', 'Trà Sữa Socola Bỉ Full Topping', 46000, 12000, 'ly', 95, 'ACTIVE', 'https://images.unsplash.com/photo-1572490122747-3968b75cc699?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-04', 0),
(UUID(), '130007', 'Hồng Trà Sữa Bá Tước Trân Châu Trắng', 42000, 10500, 'ly', 125, 'ACTIVE', 'https://images.unsplash.com/photo-1558857563-b37cf5a9161a?auto=format&fit=crop&w=600&q=80', 'cat-13', 'sup-03', 0)
ON DUPLICATE KEY UPDATE name=VALUES(name), price=VALUES(price), cost=VALUES(cost), stock=VALUES(stock), image_url=VALUES(image_url);

-- 3.4 Đá Xay & Sinh Tố (6 món: 140001 -> 140006)
INSERT INTO product (id, product_code, name, price, cost, unit, stock, status, image_url, category_id, supplier_id, version) VALUES
(UUID(), '140001', 'Cà Phê Cốt Dừa Đá Xay', 49000, 13000, 'ly', 85, 'ACTIVE', 'https://images.unsplash.com/photo-1572490122747-3968b75cc699?auto=format&fit=crop&w=600&q=80', 'cat-14', 'sup-01', 0),
(UUID(), '140002', 'Matcha Freeze Bánh Oreo Kem Tươi', 52000, 14000, 'ly', 70, 'ACTIVE', 'https://images.unsplash.com/photo-1589733955941-5eeaf752f6dd?auto=format&fit=crop&w=600&q=80', 'cat-14', 'sup-04', 0),
(UUID(), '140003', 'Sinh Tố Bơ Sáp Dừa Non', 55000, 15000, 'ly', 65, 'ACTIVE', 'https://images.unsplash.com/photo-1553530666-ba11a7da3888?auto=format&fit=crop&w=600&q=80', 'cat-14', 'sup-02', 0),
(UUID(), '140004', 'Cookie & Cream Đá Xay Socola', 52000, 14000, 'ly', 75, 'ACTIVE', 'https://images.unsplash.com/photo-1572490122747-3968b75cc699?auto=format&fit=crop&w=600&q=80', 'cat-14', 'sup-04', 0),
(UUID(), '140005', 'Sinh Tố Xoài Cát Chanh Leo', 48000, 12500, 'ly', 80, 'ACTIVE', 'https://images.unsplash.com/photo-1546173159-315724a31696?auto=format&fit=crop&w=600&q=80', 'cat-14', 'sup-03', 0),
(UUID(), '140006', 'Việt Quất Sữa Chua Đá Xay', 50000, 13500, 'ly', 70, 'ACTIVE', 'https://images.unsplash.com/photo-1553530666-ba11a7da3888?auto=format&fit=crop&w=600&q=80', 'cat-14', 'sup-02', 0)
ON DUPLICATE KEY UPDATE name=VALUES(name), price=VALUES(price), cost=VALUES(cost), stock=VALUES(stock), image_url=VALUES(image_url);

-- 3.5 Bánh & Đồ Ăn Nhẹ (6 món: 150001 -> 150006)
INSERT INTO product (id, product_code, name, price, cost, unit, stock, status, image_url, category_id, supplier_id, version) VALUES
(UUID(), '150001', 'Bánh Sừng Bò Bơ Pháp (Croissant)', 32000, 11000, 'cái', 40, 'ACTIVE', 'https://images.unsplash.com/photo-1555507036-ab1f4038808a?auto=format&fit=crop&w=600&q=80', 'cat-15', 'sup-04', 0),
(UUID(), '150002', 'Tiramisu Cà Phê Ý', 42000, 14000, 'cái', 35, 'ACTIVE', 'https://images.unsplash.com/photo-1571877227200-a0d98ea607e9?auto=format&fit=crop&w=600&q=80', 'cat-15', 'sup-04', 0),
(UUID(), '150003', 'Bánh Mousse Chanh Leo Hoàng Gia', 39000, 12000, 'cái', 30, 'ACTIVE', 'https://images.unsplash.com/photo-1587314168485-3236d6710814?auto=format&fit=crop&w=600&q=80', 'cat-15', 'sup-04', 0),
(UUID(), '150004', 'Bánh Mì Que Hải Phòng Pate Phô Mai', 20000, 6500, 'cái', 50, 'ACTIVE', 'https://images.unsplash.com/photo-1509722747041-616f39b57569?auto=format&fit=crop&w=600&q=80', 'cat-15', 'sup-04', 0),
(UUID(), '150005', 'Khô Gà Lá Chanh Xé Cay', 28000, 10000, 'đĩa', 80, 'ACTIVE', 'https://images.unsplash.com/photo-1568901346375-23c9450c58cd?auto=format&fit=crop&w=600&q=80', 'cat-15', 'sup-04', 0),
(UUID(), '150006', 'Hạt Hướng Dương Ngũ Vị', 15000, 5000, 'đĩa', 120, 'ACTIVE', 'https://images.unsplash.com/photo-1543168256-418811576931?auto=format&fit=crop&w=600&q=80', 'cat-15', 'sup-04', 0)
ON DUPLICATE KEY UPDATE name=VALUES(name), price=VALUES(price), cost=VALUES(cost), stock=VALUES(stock), image_url=VALUES(image_url);

-- 3.6 Nguyên Liệu & Vật Tư (12 món: 990001 -> 990012)
INSERT INTO product (id, product_code, name, price, cost, unit, stock, status, image_url, category_id, supplier_id, version) VALUES
(UUID(), '990001', 'Cà Phê Hạt Robusta Buôn Ma Thuột (kg)', 0, 180000, 'kg', 100, 'ACTIVE', 'https://images.unsplash.com/photo-1587734195503-904fca47e0e9?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-01', 0),
(UUID(), '990002', 'Cà Phê Hạt Arabica Cầu Đất (kg)', 0, 280000, 'kg', 80, 'ACTIVE', 'https://images.unsplash.com/photo-1559056199-641a0ac8b55e?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-01', 0),
(UUID(), '990003', 'Sữa Tươi Thanh Trùng Dalat Milk 1L', 0, 38000, 'hộp', 240, 'ACTIVE', 'https://images.unsplash.com/photo-1550583724-b2692b85b150?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-02', 0),
(UUID(), '990004', 'Sữa Đặc Ngôi Sao Phương Nam Xanh', 0, 22000, 'lon', 300, 'ACTIVE', 'https://images.unsplash.com/photo-1528750997573-59b89d56f4f7?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-02', 0),
(UUID(), '990005', 'Trà Oolong Thượng Hạng Bảo Lộc (kg)', 0, 250000, 'kg', 50, 'ACTIVE', 'https://images.unsplash.com/photo-1576092768241-dec231879fc3?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-03', 0),
(UUID(), '990006', 'Bột Matcha Uji Kyoto 500g', 0, 650000, 'gói', 25, 'ACTIVE', 'https://images.unsplash.com/photo-1536256263959-770b48d82b0a?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-03', 0),
(UUID(), '990007', 'Siro Đào Monin Chai Thủy Tinh 700ml', 0, 215000, 'chai', 60, 'ACTIVE', 'https://images.unsplash.com/photo-1551024709-8f23befc6f87?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-03', 0),
(UUID(), '990008', 'Đào Ngâm Đường Kronos Hộp 820g', 0, 48000, 'hộp', 150, 'ACTIVE', 'https://images.unsplash.com/photo-1615485290382-441e4d049cb5?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-03', 0),
(UUID(), '990009', 'Kem Béo Thực Vật Richs Lùn 454g', 0, 32000, 'hộp', 180, 'ACTIVE', 'https://images.unsplash.com/photo-1550583724-b2692b85b150?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-04', 0),
(UUID(), '990010', 'Hạt Trân Châu Đen Đài Loan Gói 3kg', 0, 110000, 'bịch', 70, 'ACTIVE', 'https://images.unsplash.com/photo-1558857563-b37cf5a9161a?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-03', 0),
(UUID(), '990011', 'Ly Giấy 2 Lớp Chịu Nhiệt 500ml', 0, 65000, 'cây', 200, 'ACTIVE', 'https://images.unsplash.com/photo-1514432324607-a09d9b4aefdd?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-05', 0),
(UUID(), '990012', 'Ống Hút Bã Mía Tự Hủy Sinh Học', 0, 35000, 'bịch', 250, 'ACTIVE', 'https://images.unsplash.com/photo-1597481499750-3e6b22637e12?auto=format&fit=crop&w=600&q=80', 'cat-99', 'sup-05', 0)
ON DUPLICATE KEY UPDATE name=VALUES(name), price=VALUES(price), cost=VALUES(cost), stock=VALUES(stock), image_url=VALUES(image_url);
