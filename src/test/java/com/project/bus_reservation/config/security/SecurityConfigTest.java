package com.project.bus_reservation.config.security;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import com.project.bus_reservation.booking.service.BookingService;
import com.project.bus_reservation.operator.service.OperatorService;
import com.project.bus_reservation.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.admin.uid}")
    private String adminUid;

    @MockitoBean
    private FirebaseAuth firebaseAuth;

    @MockitoBean
    private OperatorService operatorService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private BookingService bookingService;

    @Test
    void publicEndpoint_shouldBeAccessibleWithoutToken() throws Exception {
        when(operatorService.getAllOperators()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/operator"))
                .andExpect(status().isOk());
    }

    @Test
    void openApiDocs_shouldBeAccessibleWithoutToken() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
    }

    @Test
    void protectedEndpoint_withoutToken_shouldReturn401WithErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/user/user-123/booking"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.Code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Unauthorized: No valid Firebase token provided"));
    }

    @Test
    void protectedEndpoint_withInvalidToken_shouldReturn401WithInvalidTokenMessage() throws Exception {
        when(firebaseAuth.verifyIdToken("bad-token")).thenThrow(new RuntimeException("Token expired"));

        mockMvc.perform(get("/api/v1/user/user-123/booking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer bad-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.Code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Invalid or expired Firebase token"));
    }

    @Test
    void protectedEndpoint_withValidTokenForSameUser_shouldReturn200() throws Exception {
        FirebaseToken token = mockToken("user-123", "user@example.com");
        when(firebaseAuth.verifyIdToken("valid-user-token")).thenReturn(token);
        when(bookingService.getAllBookings("user-123")).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/user/user-123/booking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-user-token"))
                .andExpect(status().isOk());
    }

    @Test
    void protectedEndpoint_withValidTokenForDifferentUser_shouldReturn403() throws Exception {
        FirebaseToken token = mockToken("user-123", "user@example.com");
        when(firebaseAuth.verifyIdToken("valid-user-token")).thenReturn(token);

        mockMvc.perform(get("/api/v1/user/other-user/booking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-user-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.Code").value("ACCESS_DENIED"));
    }

    @Test
    void adminEndpoint_withRegularUserToken_shouldReturn403FromFilterChain() throws Exception {
        FirebaseToken token = mockToken("regular-user", "user@example.com");
        when(firebaseAuth.verifyIdToken("regular-token")).thenReturn(token);

        mockMvc.perform(post("/api/v1/operator")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer regular-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorName\":\"RedBus\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.Code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.message").value("Only admin can perform this action"));
    }

    @Test
    void adminEndpoint_withAdminToken_shouldSucceed() throws Exception {
        FirebaseToken token = mockToken(adminUid, "admin@example.com");
        when(firebaseAuth.verifyIdToken("admin-token")).thenReturn(token);

        mockMvc.perform(post("/api/v1/operator")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operatorName\":\"RedBus\"}"))
                .andExpect(status().isCreated());

        verify(operatorService).createOperator(any());
    }

    @Test
    void getAllUsers_withRegularUserToken_shouldReturn403() throws Exception {
        FirebaseToken token = mockToken("regular-user", "user@example.com");
        when(firebaseAuth.verifyIdToken("regular-token")).thenReturn(token);

        mockMvc.perform(get("/api/v1/user")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer regular-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.Code").value("ACCESS_DENIED"));
    }

    @Test
    void getAllUsers_withAdminToken_shouldReturn200() throws Exception {
        FirebaseToken token = mockToken(adminUid, "admin@example.com");
        when(firebaseAuth.verifyIdToken("admin-token")).thenReturn(token);
        when(userService.getAllUsers()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/user")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isOk());
    }

    private FirebaseToken mockToken(String uid, String email) {
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn(uid);
        when(token.getEmail()).thenReturn(email);
        when(token.getName()).thenReturn("Test User");
        when(token.isEmailVerified()).thenReturn(true);
        when(token.getIssuer()).thenReturn("https://securetoken.google.com/bus-reservation-system-4u");
        when(token.getClaims()).thenReturn(Collections.emptyMap());
        return token;
    }
}
