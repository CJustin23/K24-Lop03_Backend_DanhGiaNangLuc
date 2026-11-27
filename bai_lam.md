# Bài làm CinemaBox – Database + Backend

Họ tên: Nguyễn Trường An
Mã sinh viên: B24DTCN181
Lớp: 08-B

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [ ] I2  - [ ] I3  - [ ] Endpoint GET /api/showtimes/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có): Pha 1 làm I1 và phần Fresher; các phần I2, I3, GET /api/showtimes/{id} và mục 4.3 làm tiếp ở Pha 2.

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Em dùng khoá bi quan `@Lock(LockModeType.PESSIMISTIC_WRITE)` (`SELECT ... FOR UPDATE`) tại `ShowtimeRepository.findByIdForUpdate` bên trong `@Transactional` của `BookingService.create`, kết hợp ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`. Khi nhiều người đặt cùng lúc vào một suất chiếu, các luồng sẽ chờ khoá dòng suất chiếu đó để đọc và trừ đúng số ghế còn lại mới nhất. Em đã kiểm chứng bằng các test đa luồng sử dụng `ExecutorService` và `CountDownLatch` trong lớp `BookingTest`.

### Cách bạn hoàn tác khi thanh toán lỗi

Hàm `BookingService.create` được gắn `@Transactional`. Sau khi trừ `available_seats` của suất chiếu, hệ thống gọi `paymentGateway.charge()`; nếu thanh toán bị từ chối và ném `PaymentFailedException` (`RuntimeException`), Spring tự động rollback toàn bộ transaction để trả lại số ghế ban đầu, không lưu vé `CONFIRMED` và trả về lỗi `402 PAYMENT_FAILED` qua `GlobalExceptionHandler`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp test: `vn.rikkei.cinemabox.BookingTest`

1. `datVeThanhCong_khachGoldGiam10PhanTram_truGheVaLuuVe`: Đặt vé hợp lệ cho khách `GOLD` được giảm 10%, trả về `201`, lưu vé `CONFIRMED` có `paymentRef` và trừ ghế suất chiếu.
2. `thanhToanBiTuChoi_traVe402VaHoanTacSoGhe`: Tổng tiền vượt `1.000.000` bị từ chối trả về `402 PAYMENT_FAILED`, hoàn tác lại số ghế suất chiếu và không tạo vé mới.
3. `khongDuGhe_traVe409VaKhongThayDoiDuLieu`: Đặt vượt số ghế còn trống trả về `409 NOT_ENOUGH_SEATS` và không làm đổi số ghế.
4. `duLieuDauVaoSaiVaKhongTonTai_traVe400Va404`: Dữ liệu đặt vé sai trả về `400 VALIDATION_FAILED`; khách hoặc suất chiếu không tồn tại trả về `404 NOT_FOUND`.
5. `huyVeConfirmed_traLaiGheVaChuyenCancelled_huyLaiTraVe409`: Huỷ vé `CONFIRMED` trả về `200`, chuyển trạng thái `CANCELLED` và cộng lại ghế; huỷ lại vé đã huỷ trả về `409 INVALID_STATE`.
6. `datVeDongThoiNhieuLuong_khongBanVuotSoGhe`: 15 luồng cùng đặt vé vào suất chiếu 20 ghế (mỗi luồng 2 ghế) -> đúng 10 luồng `201`, 5 luồng `409`, ghế còn lại bằng `0`.
7. `datVeDongThoiLanThanhToanLoi_duLieuVaMaTraVeChinhXac`: 10 luồng đồng thời vào suất 25 ghế (5 luồng lỗi thanh toán `402` và 5 luồng hợp lệ `201`) -> các luồng lỗi rollback đủ ghế, 5 luồng hợp lệ đặt được 15 ghế, còn lại `10` ghế.
8. `kiemTraRangBuocSoGheKhongAmVaCacApiKhac`: Kiểm tra `CHECK (available_seats >= 0)`, API suất chiếu, API khách hàng và các câu SQL.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách viết SQL lọc suất chiếu theo ngày (I2) và lấy vé theo email (I3)? | Dùng `JOIN` các bảng và lọc `start_time >= '2026-12-05 00:00:00'` đến `< '2026-12-06 00:00:00'` | Giữ và đặt lại tên cột bằng `AS` (`room_name`, `booking_id`), thêm `ORDER BY` đúng yêu cầu đề. |
| 2 | Làm `GET /api/showtimes/{id}` sao không bị lỗi LAZY? | Chuyển entity sang `ShowtimeResponse` bên trong hàm service có `@Transactional(readOnly = true)` | Giữ nguyên và thêm `@JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")` cho `startTime`. |
| 3 | Cách chống bán vượt ghế khi nhiều người đặt vé cùng lúc? | Dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` khoá dòng `Showtime` trong `@Transactional` | Giữ cách dùng `PESSIMISTIC_WRITE` và thêm `CHECK (available_seats >= 0)` ở `schema.sql`. Đã kiểm chứng bằng test đa luồng trong `BookingTest`. |
| 4 | Cách rollback khi thanh toán lỗi và viết test đa luồng? | Đặt trong `@Transactional` để tự rollback khi ném `PaymentFailedException`; dùng `ExecutorService` và `CountDownLatch` để test | Giữ gợi ý, thêm bước nạp lại `schema.sql` và `data.sql` ở `@BeforeEach` để dữ liệu sạch giữa các test. Đã chạy `mvn test` xanh toàn bộ. |
