package com.smartparking.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartparking.config.PasswordConfig;
import com.smartparking.config.SecurityConfig;
import com.smartparking.dto.BookingRequestDTO;
import com.smartparking.dto.BookingResponseDTO;
import com.smartparking.entity.Booking;
import com.smartparking.entity.StaffUser;
import com.smartparking.filter.JwtAuthenticationFilter;
import com.smartparking.repository.BookingRepository;
import com.smartparking.repository.StaffUserRepository;
import com.smartparking.service.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests the staff JWT protection matrix: public customer endpoints stay open,
 * staff endpoints require a valid ADMIN/STAFF Bearer token.
 */
@WebMvcTest(controllers = {AuthController.class, ExitController.class,
        ParkingController.class, DataSyncController.class})
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class,
        AuthService.class, PasswordConfig.class})
@TestPropertySource(properties = {
        "jwt.secret=test-only-jwt-secret-key-for-unit-tests-32b",
        "jwt.access-token-expiration-ms=900000",
        "jwt.issuer=smart-parking-system-test",
        "jwt.audience=smart-parking-staff-test"})
class StaffApiSecurityTest {

    private static final String SECRET = "test-only-jwt-secret-key-for-unit-tests-32b";
    private static final String ISSUER = "smart-parking-system-test";
    private static final String AUDIENCE = "smart-parking-staff-test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private StaffUserRepository staffUserRepository;

    @MockBean
    private RateLimitingService rateLimitingService;

    @MockBean
    private ExitService exitService;

    @MockBean
    private DataSyncService dataSyncService;

    @MockBean
    private UPIPaymentService upiPaymentService;

    @MockBean
    private ReceiptService receiptService;

    @MockBean
    private BookingRepository bookingRepository;

    @MockBean
    private ParkingService parkingService;

    private StaffUser adminUser;
    private StaffUser customerRoleUser;

    @BeforeEach
    void setUp() {
        when(rateLimitingService.isLockAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isBookAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isReceiptAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isViewAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isGeneralAllowed(anyString())).thenReturn(true);
        when(rateLimitingService.isAuthAllowed(anyString())).thenReturn(true);

        adminUser = staffUser("testadmin", "ADMIN");
        customerRoleUser = staffUser("customer1", "CUSTOMER");

        when(staffUserRepository.findByUsername("testadmin")).thenReturn(Optional.of(adminUser));
        when(staffUserRepository.findByUsername("customer1")).thenReturn(Optional.of(customerRoleUser));
    }

    private StaffUser staffUser(String username, String role) {
        StaffUser user = new StaffUser();
        user.setId(1L);
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode("Test@123"));
        user.setFullName("Test User");
        user.setRole(role);
        user.setEnabled(true);
        return user;
    }

    private SecretKey testKey() {
        return Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    }

    private String manualToken(String subject, String role, long ttlMillis, SecretKey key,
                               String issuer, String audience) {
        Date now = new Date();
        return Jwts.builder()
                .subject(subject)
                .claim("role", role)
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMillis))
                .signWith(key)
                .compact();
    }

    private String expiredToken() {
        return manualToken("testadmin", "ADMIN", -60000, testKey(), ISSUER, AUDIENCE);
    }

    private String wrongKeyToken() {
        SecretKey otherKey = Keys.hmacShaKeyFor(
                "a-completely-different-secret-key-32b".getBytes(StandardCharsets.UTF_8));
        return manualToken("testadmin", "ADMIN", 900000, otherKey, ISSUER, AUDIENCE);
    }

    private String wrongAudienceToken() {
        return manualToken("testadmin", "ADMIN", 900000, testKey(), ISSUER, "wrong-audience");
    }

    private String tamperedToken() {
        String token = jwtService.generateToken(adminUser);
        // Corrupt the signature segment
        int lastDot = token.lastIndexOf('.');
        char[] chars = token.toCharArray();
        chars[lastDot + 5] = chars[lastDot + 5] == 'A' ? 'B' : 'A';
        return new String(chars);
    }

    // ---------- Missing / invalid tokens ----------

    @Test
    void shouldRejectExitApi_WithoutBearerToken() throws Exception {
        mockMvc.perform(get("/api/exit/active-bookings"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExitApi_WithMalformedToken() throws Exception {
        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer garbage.token.value"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExitApi_WithExpiredToken() throws Exception {
        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer " + expiredToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExitApi_WithTamperedToken() throws Exception {
        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer " + tamperedToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExitApi_WithWrongSigningKey() throws Exception {
        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer " + wrongKeyToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExitApi_WithWrongAudience() throws Exception {
        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer " + wrongAudienceToken()))
                .andExpect(status().isUnauthorized());
    }

    // ---------- Authorized / unauthorized roles ----------

    @Test
    void shouldAllowExitApi_ForAdminStaff() throws Exception {
        when(exitService.getActiveBookingsForExit()).thenReturn(Collections.emptyList());
        String token = jwtService.generateToken(adminUser);

        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void shouldAllowSyncApi_ForAdminStaff() throws Exception {
        when(dataSyncService.getExitPageSyncData()).thenReturn(new HashMap<>());
        String token = jwtService.generateToken(adminUser);

        mockMvc.perform(get("/api/sync/exit/data")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void shouldRejectExitApi_ForNonStaffRole() throws Exception {
        String token = jwtService.generateToken(customerRoleUser);

        mockMvc.perform(get("/api/exit/active-bookings")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSyncApi_WithoutToken() throws Exception {
        mockMvc.perform(get("/api/sync/exit/data"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldServeExitPage_WithoutToken() throws Exception {
        // The exit.html page shell is public because browser navigations cannot
        // carry the Authorization header. Protection is enforced at the API
        // layer (/api/exit/**, /api/sync/**, /api/auth/me), which the page's
        // client-side auth check calls before rendering any staff data.
        mockMvc.perform(get("/exit.html"))
                .andExpect(status().isOk());
    }

    // ---------- Customer-facing endpoints remain public ----------

    @Test
    void shouldAllowParkingSlots_WithoutToken() throws Exception {
        when(parkingService.getAllSlots()).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/parking-slots"))
                .andExpect(status().isOk());
    }

    @Test
    void shouldAllowCustomerBooking_WithoutToken() throws Exception {
        BookingResponseDTO response = new BookingResponseDTO("Slot booked successfully");
        response.setBookingCode("ABC12");
        when(parkingService.bookSlot(any(BookingRequestDTO.class))).thenReturn(response);

        BookingRequestDTO request = new BookingRequestDTO();
        request.setSlotId(1L);
        request.setVehicleNumber("KA01AB1234");
        request.setCustomerName("John Doe");
        request.setPhoneNumber("9876543210");
        request.setVehicleType("CAR");

        mockMvc.perform(post("/api/parking-slots/book")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingCode").value("ABC12"));
    }

    // ---------- Staff workflows ----------

    @Test
    void shouldProcessCashPaymentExit_ForStaff() throws Exception {
        Map<String, Object> exitDetails = new HashMap<>();
        exitDetails.put("bookingId", 1L);
        exitDetails.put("bookingCode", "ABC12");
        exitDetails.put("vehicleNumber", "KA01AB1234");
        exitDetails.put("customerName", "John Doe");
        exitDetails.put("phoneNumber", "9876543210");
        exitDetails.put("vehicleType", "CAR");
        exitDetails.put("slotNumber", 5);
        exitDetails.put("floor", 0);
        exitDetails.put("entryTime", "2026-12-12 10:00:00");
        exitDetails.put("exitTime", "2026-12-12 12:00:00");
        exitDetails.put("duration", "2 hours");
        exitDetails.put("hoursCharged", 2L);
        exitDetails.put("totalFee", 40.0);
        exitDetails.put("paymentMethod", "CASH");
        exitDetails.put("transactionId", null);
        exitDetails.put("paymentTime", "2026-12-12 12:00:00");

        when(exitService.processExitWithPayment(1L, "CASH", null)).thenReturn(exitDetails);
        when(dataSyncService.addExitRecord(any())).thenReturn(new HashMap<>());

        String token = jwtService.generateToken(adminUser);

        mockMvc.perform(post("/api/exit/process-payment/1")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"CASH\",\"transactionId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.paymentMethod").value("CASH"));
    }

    @Test
    void shouldRejectPaymentProcessing_WithoutToken() throws Exception {
        mockMvc.perform(post("/api/exit/process-payment/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"CASH\",\"transactionId\":null}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldGenerateUpiQr_ForStaff() throws Exception {
        Map<String, Object> feeDetails = new HashMap<>();
        feeDetails.put("totalFee", 40.0);
        feeDetails.put("bookingCode", "ABC12");
        when(exitService.calculateFee(1L)).thenReturn(feeDetails);

        Booking booking = new Booking();
        booking.setCustomerName("John Doe");
        when(exitService.findBookingById(1L)).thenReturn(Optional.of(booking));

        UPIPaymentService.PaymentQRResponse qr = new UPIPaymentService.PaymentQRResponse(
                "ABC12", 40.0, "merchant@upi", "Smart Parking",
                "upi://pay?pa=merchant@upi", "BASE64QR", "note");
        when(upiPaymentService.generatePaymentQR("ABC12", 40.0, "John Doe")).thenReturn(qr);

        String token = jwtService.generateToken(adminUser);

        mockMvc.perform(get("/api/exit/generate-upi-qr/1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.qrCodeBase64").value("BASE64QR"));
    }
}
