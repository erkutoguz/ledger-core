package io.github.erkutoguz.ledgercore.auth;

import io.github.erkutoguz.ledgercore.auth.dto.RegisterResponse;
import io.github.erkutoguz.ledgercore.security.JwtProperties;
import io.github.erkutoguz.ledgercore.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class AuthControllerTest extends AbstractPostgresIntegrationTest {

    private static final String PASSWORD = "valid-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void register_withoutToken_returns201AndPersistsNormalizedUserWithBcryptHash() throws Exception {
        Instant before = Instant.now();

        String body = credentials("register", "Alice@Example.test", PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.userId").isNotEmpty())
                .andExpect(jsonPath("$.email").value("alice@example.test"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.*").value(hasSize(3)))
                .andReturn().getResponse().getContentAsString();

        RegisterResponse response = objectMapper.readValue(body, RegisterResponse.class);
        User stored = userRepository.findById(response.userId()).orElseThrow();
        assertThat(stored.getEmail()).isEqualTo(response.email());
        assertThat(stored.getCreatedAt()).isBetween(before, Instant.now());
        assertThat(response.createdAt()).isCloseTo(stored.getCreatedAt(), within(1, ChronoUnit.MICROS));
        assertThat(stored.getRole()).isEqualTo(UserRole.USER);
        assertThat(stored.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(passwordEncoder).isInstanceOf(BCryptPasswordEncoder.class);
        assertThat(stored.getPasswordHash()).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, stored.getPasswordHash())).isTrue();
    }

    @Test
    void register_paddedEmail_returnsTrimmedLowercaseEmail() throws Exception {
        credentials("register", "  Alice@Example.test  ", PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("alice@example.test"));

        assertThat(userRepository.findByEmailIgnoreCase("alice@example.test")).isPresent();
    }

    @Test
    void register_caseInsensitiveDuplicate_returns409() throws Exception {
        userRepository.save(User.create("alice@example.test", passwordEncoder.encode(PASSWORD)));

        credentials("register", "ALICE@EXAMPLE.TEST", PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Email is already registered"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @ParameterizedTest
    @MethodSource("invalidRegistrations")
    void register_invalidInput_returns400WithoutPersistingUser(String email, String password) throws Exception {
        credentials("register", email, password)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        assertThat(userRepository.count()).isZero();
    }

    static Stream<Arguments> invalidRegistrations() {
        return Stream.of(
                Arguments.of(" ", PASSWORD),
                Arguments.of("invalid-email", PASSWORD),
                Arguments.of("alice@example.test", "1234567"),
                Arguments.of("alice@example.test", "a".repeat(73)),
                Arguments.of("alice@example.test", "é".repeat(37))
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"Alice@EXAMPLE.test", "  Alice@EXAMPLE.test  "})
    void login_withoutToken_acceptsNormalizedEmailAndReturnsAccessToken(String email) throws Exception {
        userRepository.save(User.create("alice@example.test", passwordEncoder.encode(PASSWORD)));

        credentials("login", email, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(jwtProperties.accessTokenExpiration().toSeconds()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown-email", "wrong-password", "disabled-user"})
    void login_invalidCredentials_returnsIdenticalGeneric401(String scenario) throws Exception {
        User user = userRepository.save(User.create("alice@example.test", passwordEncoder.encode(PASSWORD)));
        if (scenario.equals("disabled-user")) {
            jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", user.getId());
        }
        String email = scenario.equals("unknown-email") ? "unknown@example.test" : user.getEmail();
        String password = scenario.equals("wrong-password") ? "wrong-password" : PASSWORD;

        credentials("login", email, password)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void health_withoutToken_returns200() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private ResultActions credentials(String action, String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))));
    }
}
