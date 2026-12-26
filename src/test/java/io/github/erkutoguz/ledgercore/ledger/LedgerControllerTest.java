package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.GlobalExceptionHandler;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import io.github.erkutoguz.ledgercore.common.exception.ResourceNotFoundException;
import io.github.erkutoguz.ledgercore.common.ratelimit.RateLimitConfig;
import io.github.erkutoguz.ledgercore.common.ratelimit.RateLimitService;
import io.github.erkutoguz.ledgercore.idempotency.IdempotencyService;
import io.github.erkutoguz.ledgercore.ledger.dto.WithdrawRequest;
import io.github.erkutoguz.ledgercore.security.JwtConfig;
import io.github.erkutoguz.ledgercore.security.JwtProperties;
import io.github.erkutoguz.ledgercore.security.RestAccessDeniedHandler;
import io.github.erkutoguz.ledgercore.security.RestAuthenticationEntryPoint;
import io.github.erkutoguz.ledgercore.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@WebMvcTest(LedgerController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, RateLimitConfig.class})
class LedgerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LedgerService ledgerService;

    @MockitoBean
    private StatementService statementService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private RateLimitService rateLimitService;

    @Test
    void getStatement_unauthenticated_returns401() throws Exception {
        UUID accountId = UUID.randomUUID();

        mockMvc.perform(get("/api/accounts/{accountId}/statement", accountId))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"))
                .andExpect(jsonPath("$.instance").value("/api/accounts/" + accountId + "/statement"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verifyNoInteractions(ledgerService, statementService, jwtDecoder);
    }

    @Test
    void getStatement_malformedBearerToken_returns401() throws Exception {
        UUID accountId = UUID.randomUUID();
        when(jwtDecoder.decode("malformed-token")).thenThrow(new BadJwtException("Malformed token"));

        mockMvc.perform(get("/api/accounts/{accountId}/statement", accountId)
                        .header("Authorization", "Bearer malformed-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"))
                .andExpect(jsonPath("$.instance").value("/api/accounts/" + accountId + "/statement"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verify(jwtDecoder).decode("malformed-token");
        verifyNoInteractions(ledgerService, statementService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "not-a-uuid"})
    void getStatement_signedTokenWithInvalidSubject_returns401(String subject) throws Exception {
        JwtConfig config = new JwtConfig();
        JwtProperties properties = new JwtProperties(
                Base64.getEncoder().encodeToString(new byte[32]), "ledger-core-test", Duration.ofMinutes(15)
        );
        var key = config.jwtSecretKey(properties);
        JwtDecoder realDecoder = config.jwtDecoder(key, properties);
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenExpiration()))
                .claim("role", "USER");
        if (subject != null) {
            claims.subject(subject);
        }
        String token = config.jwtEncoder(key).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()
        )).getTokenValue();
        when(jwtDecoder.decode(token)).thenAnswer(invocation -> realDecoder.decode(invocation.getArgument(0)));

        mockMvc.perform(get("/api/accounts/{accountId}/statement", UUID.randomUUID())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Invalid token subject"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verify(jwtDecoder).decode(token);
        verifyNoInteractions(ledgerService, statementService);
    }

    @Test
    void deposit_invalidBody_returns400() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        mockMvc.perform(post("/api/ledger/deposits")
                        .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "USER")))
                        .header("Idempotency-Key", "invalid-deposit")
                        .contentType("application/json")
                        .content("""
                                {"targetAccountId":"%s","amount":0}
                                """.formatted(accountId)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("amount must be greater than 0"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verifyNoInteractions(ledgerService, statementService);
    }

    @Test
    void getStatement_invalidCursor_returns400() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(statementService.getStatement(eq(userId), eq(accountId), eq("%%%"), eq(20)))
                .thenThrow(new InvalidArgumentException("Invalid cursor"));

        mockMvc.perform(get("/api/accounts/{accountId}/statement", accountId)
                        .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "USER")))
                        .param("cursor", "%%%"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Invalid cursor"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void getStatement_accountNotFound_returns404() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(statementService.getStatement(eq(userId), eq(accountId), eq(null), eq(20)))
                .thenThrow(new ResourceNotFoundException("Account not found"));

        mockMvc.perform(get("/api/accounts/{accountId}/statement", accountId)
                        .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "USER"))))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Account not found"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void withdraw_invalidState_returns409() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(ledgerService.withdraw(eq(userId), eq(accountId), eq(100L), eq("withdrawal")))
                .thenThrow(new InvalidStateException("Account cannot be debited"));
        when(idempotencyService.<LedgerTransactionResult>execute(
                eq(userId), eq("withdrawal-key"), eq(JournalEntryType.WITHDRAW.name()),
                any(WithdrawRequest.class), eq(HttpStatus.CREATED), any()
        )).thenAnswer(invocation -> {
            Supplier<IdempotencyService.IdempotentResult<LedgerTransactionResult>> action = invocation.getArgument(5);
            return action.get();
        });

        mockMvc.perform(post("/api/ledger/withdrawals")
                        .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "USER")))
                        .header("Idempotency-Key", "withdrawal-key")
                        .contentType("application/json")
                        .content("""
                                {"sourceAccountId":"%s","amount":100,"description":"withdrawal"}
                                """.formatted(accountId)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Account cannot be debited"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }
}
