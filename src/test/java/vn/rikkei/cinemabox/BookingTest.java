package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @BeforeEach
    void resetDatabaseBefore() throws Exception {
        resetDatabase();
    }

    @AfterEach
    void resetDatabaseAfter() throws Exception {
        resetDatabase();
    }

    private void resetDatabase() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS reviews CASCADE");
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("schema.sql"),
                new ClassPathResource("data.sql"));
        populator.setSqlScriptEncoding("UTF-8");
        try (Connection conn = dataSource.getConnection()) {
            populator.populate(conn);
        }
    }

    @Test
    void datVeThanhCong_khachGoldGiam10PhanTram_truGheVaLuuVe() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 1, \"showtimeId\": 1, \"quantity\": 2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.showtimeId").value(1))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(216000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        Showtime showtime = showtimeRepository.findById(1L).orElseThrow();
        assertEquals(33, showtime.getAvailableSeats());
    }

    @Test
    void thanhToanBiTuChoi_traVe402VaHoanTacSoGhe() throws Exception {
        int initialSeats = showtimeRepository.findById(11L).orElseThrow().getAvailableSeats();
        long initialBookingCount = bookingRepository.count();

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 2, \"showtimeId\": 11, \"quantity\": 8}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Showtime afterShowtime = showtimeRepository.findById(11L).orElseThrow();
        assertEquals(initialSeats, afterShowtime.getAvailableSeats());
        assertEquals(initialBookingCount, bookingRepository.count());
    }

    @Test
    void khongDuGhe_traVe409VaKhongThayDoiDuLieu() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 2, \"showtimeId\": 7, \"quantity\": 9}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        Showtime showtime = showtimeRepository.findById(7L).orElseThrow();
        assertEquals(8, showtime.getAvailableSeats());
    }

    @Test
    void duLieuDauVaoSaiVaKhongTonTai_traVe400Va404() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": null, \"showtimeId\": 1, \"quantity\": 11}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details").isArray())
                .andExpect(jsonPath("$.details.length()").value(2));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 9999, \"showtimeId\": 1, \"quantity\": 1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 1, \"showtimeId\": 9999, \"quantity\": 1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void huyVeConfirmed_traLaiGheVaChuyenCancelled_huyLaiTraVe409() throws Exception {
        int beforeSeats = showtimeRepository.findById(1L).orElseThrow().getAvailableSeats();

        mvc.perform(post("/api/bookings/1/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        int afterSeats = showtimeRepository.findById(1L).orElseThrow().getAvailableSeats();
        assertEquals(beforeSeats + 2, afterSeats);

        mvc.perform(post("/api/bookings/1/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        mvc.perform(post("/api/bookings/9999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void datVeDongThoiNhieuLuong_khongBanVuotSoGhe() throws Exception {
        // Suất chiếu id=6 có available_seats=20, price=110000
        long showtimeId = 6L;
        int initialSeats = showtimeRepository.findById(showtimeId).orElseThrow().getAvailableSeats();
        int initialConfirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtimeId);

        int threads = 15;
        int quantityPerRequest = 2; // Tổng cầu = 30 ghế > 20 ghế có sẵn
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger();
        AtomicInteger notEnoughSeatsCount = new AtomicInteger();

        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                int httpStatus = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\": 2, \"showtimeId\": " + showtimeId + ", \"quantity\": " + quantityPerRequest + "}"))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                if (httpStatus == 201) {
                    createdCount.incrementAndGet();
                } else if (httpStatus == 409) {
                    notEnoughSeatsCount.incrementAndGet();
                }
                return httpStatus;
            }));
        }

        ready.await();
        start.countDown();
        for (Future<Integer> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertEquals(10, createdCount.get());
        assertEquals(5, notEnoughSeatsCount.get());

        Showtime updated = showtimeRepository.findById(showtimeId).orElseThrow();
        assertEquals(0, updated.getAvailableSeats());

        int finalConfirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtimeId);
        int newlySoldSeats = finalConfirmedSeats - initialConfirmedSeats;
        assertEquals(initialSeats, updated.getAvailableSeats() + newlySoldSeats);
    }

    @Test
    void datVeDongThoiLanThanhToanLoi_duLieuVaMaTraVeChinhXac() throws Exception {
        // Suất chiếu id=11 có available_seats=25, price=130000
        long showtimeId = 11L;
        int initialSeats = showtimeRepository.findById(showtimeId).orElseThrow().getAvailableSeats();
        int initialConfirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtimeId);

        int failPaymentThreads = 5; // quantity=9 -> 9 * 130000 = 1,170,000 > 1,000,000 -> 402
        int validThreads = 5;       // quantity=3 -> 3 * 130000 = 390,000 -> cả 5 luồng thành công (15 ghế, còn lại 10 ghế >= 9)
        int totalThreads = failPaymentThreads + validThreads;

        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger status201 = new AtomicInteger();
        AtomicInteger status402 = new AtomicInteger();
        AtomicInteger status409 = new AtomicInteger();

        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < totalThreads; i++) {
            final int qty = (i < failPaymentThreads) ? 9 : 3;
            futures.add(executor.submit((Callable<Integer>) () -> {
                ready.countDown();
                start.await();
                int st = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\": 2, \"showtimeId\": " + showtimeId + ", \"quantity\": " + qty + "}"))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                if (st == 201) {
                    status201.incrementAndGet();
                } else if (st == 402) {
                    status402.incrementAndGet();
                } else if (st == 409) {
                    status409.incrementAndGet();
                }
                return st;
            }));
        }

        ready.await();
        start.countDown();
        for (Future<Integer> f : futures) {
            f.get();
        }
        executor.shutdown();

        assertEquals(5, status402.get());
        assertEquals(5, status201.get());
        assertEquals(0, status409.get());

        Showtime updated = showtimeRepository.findById(showtimeId).orElseThrow();
        assertEquals(10, updated.getAvailableSeats());

        int finalConfirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtimeId);
        int newlySoldSeats = finalConfirmedSeats - initialConfirmedSeats;
        assertEquals(initialSeats, updated.getAvailableSeats() + newlySoldSeats);

        for (Booking b : bookingRepository.findAll()) {
            if ("CONFIRMED".equals(b.getStatus())) {
                assertNotNull(b.getPaymentRef());
                assertFalse(b.getPaymentRef().isBlank());
            }
        }
    }

    @Test
    void kiemTraRangBuocSoGheKhongAmVaCacApiKhac() throws Exception {
        // Kiểm tra DB-JA1: CSDL tự chặn available_seats âm
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = 1"));

        // Kiểm tra GET /api/showtimes/{id}
        mvc.perform(get("/api/showtimes/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.movieTitle").value("Biệt Đội Sấm Sét"))
                .andExpect(jsonPath("$.roomName").value("Phòng IMAX"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T19:00:00"))
                .andExpect(jsonPath("$.price").value(120000))
                .andExpect(jsonPath("$.availableSeats").value(35));

        mvc.perform(get("/api/showtimes/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Kiểm tra API Khách hàng
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\": \"Trần Thị Thu\", \"email\": \"thu.tran@example.com\", \"phone\": \"0912345678\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"));

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\": \"Trần Thị Thu\", \"email\": \"thu.tran@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\": \"\", \"email\": \"sai-email\", \"phone\": \"123\", \"memberLevel\": \"VIP\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.length()").value(4));

        mvc.perform(get("/api/customers/9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("thu.tran@example.com"));

        mvc.perform(get("/api/customers/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(get("/api/customers?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(9))
                .andExpect(jsonPath("$.totalPages").value(1));

        mvc.perform(get("/api/customers?page=-1&size=10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=0&size=51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        // Kiểm tra thực thi tất cả tệp SQL
        List<Map<String, Object>> i1 = jdbcTemplate.queryForList(Files.readString(Path.of("sql/intern/i1_phim_hanh_dong.sql")));
        assertEquals(4, i1.size());

        List<Map<String, Object>> i2 = jdbcTemplate.queryForList(Files.readString(Path.of("sql/intern/i2_suat_chieu_05_12.sql")));
        assertEquals(6, i2.size());

        List<Map<String, Object>> i3 = jdbcTemplate.queryForList(Files.readString(Path.of("sql/intern/i3_ve_cua_khach.sql")));
        assertEquals(3, i3.size());

        jdbcTemplate.execute(Files.readString(Path.of("sql/fresher/f1_reviews.sql")));
        jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating, content) VALUES (1, 1, 5, 'Phim hay')");
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 1, 4)"));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("INSERT INTO reviews (customer_id, movie_id, rating) VALUES (1, 2, 6)"));

        List<Map<String, Object>> f2 = jdbcTemplate.queryForList(Files.readString(Path.of("sql/fresher/f2_doanh_thu_theo_phim.sql")));
        assertEquals(10, f2.size());
        assertTrue(f2.stream().anyMatch(r -> ((Number) r.get("doanh_thu")).longValue() == 0L));

        List<Map<String, Object>> f3 = jdbcTemplate.queryForList(Files.readString(Path.of("sql/fresher/f3_khach_chi_tieu_cao.sql")));
        assertEquals(4, f3.size());
    }
}
