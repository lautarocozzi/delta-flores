package DeltaFlores.web.controller;

import DeltaFlores.web.entities.AppRole;
import DeltaFlores.web.entities.User;
import DeltaFlores.web.entities.UserSession;
import DeltaFlores.web.repository.UserRepository;
import DeltaFlores.web.repository.UserSessionRepository;
import DeltaFlores.web.security.CustomUserDetails;
import DeltaFlores.web.security.JwtUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests for multi-device session management (tasks 6.1 and 6.2).
 * <p>
 * Requires a running PostgreSQL instance (see application.properties).
 * All tests are transactional and roll back after each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Rollback
class SessionManagementE2ETest {

    private static final String PASSWORD = "test1234";
    private static final String UA_A = "Mozilla/5.0 (X11; Linux x86_64) Chrome/120.0 Safari/537.36";
    private static final String UA_B = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Firefox/121.0";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private UserSessionRepository userSessionRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;
    @Autowired private EntityManager entityManager;

    private User user;

    @BeforeEach
    void setUp() {
        String username = "session_e2e_" + UUID.randomUUID().toString().substring(0, 8);
        user = new User();
        user.setUsername(username);
        user.setEmail(username + "@test.local");
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setNombre("Session");
        user.setApellido("E2E");
        user.setRol(AppRole.ROLE_GROWER);
        user.setFechaRegistro(LocalDate.now());
        user = userRepository.save(user);
    }

    /** Result of a login: access token + refresh cookie value. */
    private record Login(String accessToken, String refreshToken, UUID sessionId) {}

    private Login login(String userAgent) throws Exception {
        MvcResult result = mockMvc.perform(post("/login")
                        .header("User-Agent", userAgent)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("username", user.getUsername(), "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Cookie refresh = result.getResponse().getCookie("refresh_token");
        assertThat(refresh).isNotNull();
        return new Login(body.get("access_token").asText(), refresh.getValue(),
                jwtUtils.extractSessionId(refresh.getValue()));
    }

    private JsonNode listSessions(Login login) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/sessions")
                        .header("Authorization", "Bearer " + login.accessToken())
                        .cookie(new Cookie("refresh_token", login.refreshToken())))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private int countSessionIds(JsonNode groups) {
        int n = 0;
        for (JsonNode g : groups) {
            n += g.get("sessionIds").size();
        }
        return n;
    }

    private boolean listContains(JsonNode groups, UUID id) {
        for (JsonNode g : groups) {
            for (JsonNode sid : g.get("sessionIds")) {
                if (sid.asText().equals(id.toString())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    @DisplayName("6.1 login -> list -> revoke -> refresh 401 -> revoke-all keeps only current")
    void fullSessionLifecycle() throws Exception {
        // Login on device A: session persisted and token carries session_id
        Login a = login(UA_A);
        assertThat(a.sessionId()).isNotNull();
        UserSession persisted = userSessionRepository.findById(a.sessionId()).orElseThrow();
        assertThat(persisted.isRevoked()).isFalse();
        assertThat(persisted.getUser().getId()).isEqualTo(user.getId());

        // List shows it, flagged as current
        JsonNode groups = listSessions(a);
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).get("isCurrent").asBoolean()).isTrue();
        assertThat(listContains(groups, a.sessionId())).isTrue();

        // Login on device B (different UA => separate session)
        Login b = login(UA_B);
        assertThat(b.sessionId()).isNotEqualTo(a.sessionId());
        assertThat(countSessionIds(listSessions(a))).isEqualTo(2);

        // Revoke B from A
        mockMvc.perform(delete("/api/auth/sessions/" + b.sessionId())
                        .header("Authorization", "Bearer " + a.accessToken())
                        .cookie(new Cookie("refresh_token", a.refreshToken())))
                .andExpect(status().isOk());

        // Refresh with B's revoked token => 401
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refresh_token", b.refreshToken())))
                .andExpect(status().isUnauthorized());

        // Revoked session no longer listed
        entityManager.flush();
        entityManager.clear();
        assertThat(listContains(listSessions(a), b.sessionId())).isFalse();

        // Login on device C, then revoke-all from A => only A remains active
        Login c = login("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) Safari/605.1.15");
        assertThat(countSessionIds(listSessions(a))).isEqualTo(2);

        mockMvc.perform(delete("/api/auth/sessions")
                        .header("Authorization", "Bearer " + a.accessToken())
                        .cookie(new Cookie("refresh_token", a.refreshToken())))
                .andExpect(status().isOk());

        entityManager.flush();
        entityManager.clear();
        JsonNode remaining = listSessions(a);
        assertThat(countSessionIds(remaining)).isEqualTo(1);
        assertThat(listContains(remaining, a.sessionId())).isTrue();

        // C is dead, A still refreshes
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refresh_token", c.refreshToken())))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refresh_token", a.refreshToken())))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("6.2 legacy refresh token (no session_id) is migrated to a new session on refresh")
    void legacyRefreshTokenIsMigratedToSession() throws Exception {
        CustomUserDetails details = new CustomUserDetails(user.getId(), user.getUsername(), "",
                AuthorityUtils.createAuthorityList(AppRole.ROLE_GROWER.name()));
        // Legacy overload: no session_id claim
        String legacyToken = jwtUtils.generateRefreshToken(details);
        assertThat(jwtUtils.extractSessionId(legacyToken)).isNull();
        long before = userSessionRepository.count();

        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .header("User-Agent", UA_A)
                        .cookie(new Cookie("refresh_token", legacyToken)))
                .andExpect(status().isOk())
                .andReturn();

        // Exactly one new session row for the user
        entityManager.flush();
        entityManager.clear();
        assertThat(userSessionRepository.count()).isEqualTo(before + 1);

        // New refresh cookie carries a session_id matching that row
        Cookie newCookie = result.getResponse().getCookie("refresh_token");
        assertThat(newCookie).isNotNull();
        UUID newSessionId = jwtUtils.extractSessionId(newCookie.getValue());
        assertThat(newSessionId).isNotNull();
        UserSession row = userSessionRepository.findById(newSessionId).orElseThrow();
        assertThat(row.getUser().getId()).isEqualTo(user.getId());
        assertThat(row.isRevoked()).isFalse();

        // A new access token is returned
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("access_token").asText()).isNotBlank();

        // Subsequent refresh with the new cookie works (normal session validation)
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refresh_token", newCookie.getValue())))
                .andExpect(status().isOk());
    }

    private CustomUserDetails details() {
        return new CustomUserDetails(user.getId(), user.getUsername(), "",
                AuthorityUtils.createAuthorityList(AppRole.ROLE_GROWER.name()));
    }

    @Test
    @DisplayName("6.3 legacy migration with an existing same-UA session keeps that session valid and adds a new row")
    void legacyMigrationDoesNotTouchExistingSameUaSession() throws Exception {
        Login existing = login(UA_A);
        long before = userSessionRepository.count();

        String legacyToken = jwtUtils.generateRefreshToken(details());
        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .header("User-Agent", UA_A)
                        .cookie(new Cookie("refresh_token", legacyToken)))
                .andExpect(status().isOk())
                .andReturn();

        entityManager.flush();
        entityManager.clear();
        assertThat(userSessionRepository.count()).isEqualTo(before + 1);
        UUID migratedId = jwtUtils.extractSessionId(result.getResponse().getCookie("refresh_token").getValue());
        assertThat(migratedId).isNotEqualTo(existing.sessionId());

        // The pre-existing session is untouched: its original cookie still refreshes
        assertThat(userSessionRepository.findById(existing.sessionId()).orElseThrow().isRevoked()).isFalse();
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refresh_token", existing.refreshToken())))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("6.4 legacy token of a deleted user -> 401, cookie cleared, no session created")
    void legacyTokenOfDeletedUserIsRejected() throws Exception {
        String legacyToken = jwtUtils.generateRefreshToken(details());
        userRepository.delete(user);
        entityManager.flush();
        entityManager.clear();
        long before = userSessionRepository.count();

        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .header("User-Agent", UA_A)
                        .cookie(new Cookie("refresh_token", legacyToken)))
                .andExpect(status().isUnauthorized())
                .andReturn();

        Cookie cleared = result.getResponse().getCookie("refresh_token");
        assertThat(cleared).isNotNull();
        assertThat(cleared.getMaxAge()).isZero();
        assertThat(userSessionRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("6.5 migrated refresh token never outlives the legacy token")
    void migratedTokenExpiryIsCappedToLegacyRemaining() throws Exception {
        String legacyToken = jwtUtils.generateRefreshToken(details());
        java.util.Date legacyExp = jwtUtils.extractExpiration(legacyToken);

        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .header("User-Agent", UA_A)
                        .cookie(new Cookie("refresh_token", legacyToken)))
                .andExpect(status().isOk())
                .andReturn();

        Cookie cookie = result.getResponse().getCookie("refresh_token");
        assertThat(cookie).isNotNull();
        java.util.Date newExp = jwtUtils.extractExpiration(cookie.getValue());
        assertThat(newExp).isEqualTo(legacyExp);
        long remainingSeconds = (legacyExp.getTime() - System.currentTimeMillis()) / 1000;
        assertThat(cookie.getMaxAge()).isLessThanOrEqualTo((int) remainingSeconds + 1);
    }
}
