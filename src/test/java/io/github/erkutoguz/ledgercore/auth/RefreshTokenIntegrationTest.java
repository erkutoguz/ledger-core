package io.github.erkutoguz.ledgercore.auth;

import io.github.erkutoguz.ledgercore.auth.dto.LoginResponse;
import io.github.erkutoguz.ledgercore.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class RefreshTokenIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EMAIL = "refresh@example.test";
    private static final String PASSWORD = "valid-password";
    private static final String UNKNOWN_TOKEN = "unknown-refresh-token";
    private static final int TASK_TIMEOUT_SECONDS = 20;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Test
    void login_withoutAccessJwt_returnsRefreshTokenAndStoresOnlyItsSha256Hash() throws Exception {
        LoginResponse response = login();

        assertThat(response.refreshToken()).isNotBlank().matches("[A-Za-z0-9_-]{43}");
        assertThat(Base64.getUrlDecoder().decode(response.refreshToken())).hasSize(32);
        assertThat(response.tokenType()).isEqualTo("Bearer");

        String storedHash = jdbcTemplate.queryForObject("SELECT token_hash FROM refresh_tokens", String.class);
        assertThat(storedHash).matches("[0-9a-f]{64}")
                .isEqualTo(sha256(response.refreshToken()))
                .isNotEqualTo(response.refreshToken());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_tokens WHERE token_hash = ?",
                Integer.class, response.refreshToken())).isZero();
        assertThat(revokedAt(response.refreshToken())).isNull();
    }

    @Test
    void refresh_validToken_rotatesAndRejectsReuseOfOldToken() throws Exception {
        LoginResponse original = login();

        MvcResult result = tokenRequest("refresh", original.refreshToken())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();
        LoginResponse rotated = readLoginResponse(result);

        assertThat(rotated.accessToken()).isNotBlank();
        assertThat(jwtDecoder.decode(rotated.accessToken()).getSubject())
                .isEqualTo(jwtDecoder.decode(original.accessToken()).getSubject());
        assertThat(rotated.refreshToken()).isNotBlank().isNotEqualTo(original.refreshToken());
        assertThat(revokedAt(original.refreshToken())).isNotNull();
        assertThat(revokedAt(rotated.refreshToken())).isNull();
        assertThat(activeTokenCount()).isEqualTo(1);

        assertUnauthorized(tokenRequest("refresh", original.refreshToken()).andReturn());
        // Replaying the predecessor must not invalidate its replacement.
        tokenRequest("refresh", rotated.refreshToken()).andExpect(status().isOk());
    }

    @Test
    void logout_validRepeatedAndUnknownTokens_returns204AndPreventsRefresh() throws Exception {
        String token = login().refreshToken();

        tokenRequest("logout", token)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        Timestamp firstRevocation = revokedAt(token);
        assertThat(firstRevocation).isNotNull();
        assertUnauthorized(tokenRequest("refresh", token).andReturn());

        tokenRequest("logout", token)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        tokenRequest("logout", UNKNOWN_TOKEN)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        assertThat(revokedAt(token)).isEqualTo(firstRevocation);
        assertThat(activeTokenCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "expired"})
    void refresh_unknownOrExpiredToken_returns401ProblemDetail(String scenario) throws Exception {
        String token = login().refreshToken();
        if (scenario.equals("expired")) {
            // Keep created_at < expires_at while making the token unambiguously expired.
            assertThat(jdbcTemplate.update("""
                    UPDATE refresh_tokens
                       SET created_at = NOW() - INTERVAL '2 days',
                           expires_at = NOW() - INTERVAL '1 day'
                     WHERE token_hash = ?
                    """, sha256(token))).isEqualTo(1);
        } else {
            token = UNKNOWN_TOKEN;
        }

        assertUnauthorized(tokenRequest("refresh", token).andReturn());
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void refresh_disabledUser_commitsRevocationAndRejectsTokenAfterReenable() throws Exception {
        String token = login().refreshToken();
        assertThat(jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE email = ?", EMAIL))
                .isEqualTo(1);

        assertUnauthorized(tokenRequest("refresh", token).andReturn());
        Timestamp revocation = revokedAt(token);
        assertThat(revocation).isNotNull();
        assertThat(activeTokenCount()).isZero();

        assertThat(jdbcTemplate.update("UPDATE users SET status = 'ACTIVE' WHERE email = ?", EMAIL))
                .isEqualTo(1);
        assertUnauthorized(tokenRequest("refresh", token).andReturn());
        assertThat(revokedAt(token)).isEqualTo(revocation);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void refresh_twoConcurrentRequests_onlyOneSucceeds() throws Exception {
        String token = login().refreshToken();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> futures = new ArrayList<>(2);

        try {
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent refresh start");
                    }
                    return tokenRequest("refresh", token).andReturn();
                }));
            }
            assertThat(ready.await(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<MvcResult> results = new ArrayList<>(2);
            for (Future<MvcResult> future : futures) {
                results.add(future.get(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertThat(results).extracting(result -> result.getResponse().getStatus())
                    .containsExactlyInAnyOrder(200, 401);
            MvcResult rejected = results.stream()
                    .filter(result -> result.getResponse().getStatus() == 401).findFirst().orElseThrow();
            assertUnauthorized(rejected);
            MvcResult winner = results.stream()
                    .filter(result -> result.getResponse().getStatus() == 200).findFirst().orElseThrow();
            LoginResponse rotated = readLoginResponse(winner);
            assertThat(rotated.refreshToken()).isNotBlank().isNotEqualTo(token);
            assertThat(rotated.accessToken()).isNotBlank();
            assertThat(rotated.tokenType()).isEqualTo("Bearer");
            assertThat(revokedAt(token)).isNotNull();
            assertThat(revokedAt(rotated.refreshToken())).isNull();
            assertThat(activeTokenCount()).isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM refresh_tokens", Integer.class))
                    .isEqualTo(2);
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }
    }

    @ParameterizedTest
    @MethodSource("invalidTokenBodies")
    void refreshAndLogout_invalidOrUnreadableBody_returns400ProblemDetail(String action, String body)
            throws Exception {
        mockMvc.perform(post("/api/auth/" + action).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    static Stream<Arguments> invalidTokenBodies() {
        return Stream.of("refresh", "logout").flatMap(action -> Stream.of(
                "{\"refreshToken\":\"\"}",
                "{\"refreshToken\":\"   \"}",
                "{}",
                "{\"refreshToken\":null}",
                "",
                "{\"refreshToken\":",
                "null"
        ).map(body -> Arguments.of(action, body)));
    }

    private LoginResponse login() throws Exception {
        userRepository.save(User.create(EMAIL, passwordEncoder.encode(PASSWORD)));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();
        return readLoginResponse(result);
    }

    private ResultActions tokenRequest(String action, String token) throws Exception {
        return mockMvc.perform(post("/api/auth/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("refreshToken", token))));
    }

    private LoginResponse readLoginResponse(MvcResult result) throws Exception {
        return objectMapper.readValue(result.getResponse().getContentAsString(), LoginResponse.class);
    }

    private void assertUnauthorized(MvcResult result) throws Exception {
        status().isUnauthorized().match(result);
        content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON).match(result);
        jsonPath("$.status").value(401).match(result);
        jsonPath("$.title").value("Unauthorized").match(result);
        jsonPath("$.detail").isNotEmpty().match(result);
    }

    private Timestamp revokedAt(String token) throws Exception {
        return jdbcTemplate.queryForObject(
                "SELECT revoked_at FROM refresh_tokens WHERE token_hash = ?", Timestamp.class, sha256(token));
    }

    private int activeTokenCount() {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM refresh_tokens WHERE revoked_at IS NULL AND expires_at > NOW()
                """, Integer.class);
    }

    private String sha256(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
    }
}
