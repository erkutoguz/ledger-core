package io.github.erkutoguz.ledgercore.security;

import io.github.erkutoguz.ledgercore.auth.User;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private final JwtConfig config = new JwtConfig();
    private final JwtProperties properties = new JwtProperties(
            Base64.getEncoder().encodeToString(new byte[32]), "ledger-core-test", Duration.ofMinutes(15)
    );
    private final JwtEncoder encoder = config.jwtEncoder(config.jwtSecretKey(properties));
    private final JwtDecoder decoder = config.jwtDecoder(config.jwtSecretKey(properties), properties);
    private final JwtService jwtService = new JwtService(properties, encoder);

    @Test
    void generateAccessToken_validUser_hasConfiguredClaimsAndExpiration() {
        User user = userWithId();
        Instant before = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        Jwt token = decoder.decode(jwtService.generateAccessToken(user));

        assertThat(token.getSubject()).isEqualTo(user.getId().toString());
        assertThat(token.getClaimAsString("iss")).isEqualTo(properties.issuer());
        assertThat(token.getClaimAsString("role")).isEqualTo(user.getRole().name());
        assertThat(token.getIssuedAt()).isBetween(before, Instant.now());
        assertThat(token.getExpiresAt()).isEqualTo(token.getIssuedAt().plus(properties.accessTokenExpiration()));
        assertThat(jwtService.getAccessTokenExpirationSeconds())
                .isEqualTo(properties.accessTokenExpiration().toSeconds())
                .isEqualTo(Duration.between(token.getIssuedAt(), token.getExpiresAt()).toSeconds());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"id", "role"})
    void generateAccessToken_nullUserIdOrRole_throwsInvalidArgument(String nullField) {
        User user = null;
        if (nullField != null) {
            user = userWithId();
            ReflectionTestUtils.setField(user, nullField, null);
        }
        User invalidUser = user;

        assertThatThrownBy(() -> jwtService.generateAccessToken(invalidUser))
                .isInstanceOf(InvalidArgumentException.class);
    }

    @Test
    void decode_expiredToken_isRejected() {
        Instant now = Instant.now();
        String token = encode(properties.issuer(), now.minusSeconds(600), now.minusSeconds(300));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_wrongSigningSecret_isRejected() {
        JwtProperties otherProperties = new JwtProperties(
                Base64.getEncoder().encodeToString("another-test-secret-of-32-bytes!!".getBytes(StandardCharsets.UTF_8)),
                properties.issuer(), properties.accessTokenExpiration()
        );
        JwtService otherService = new JwtService(
                otherProperties, config.jwtEncoder(config.jwtSecretKey(otherProperties))
        );
        String token = otherService.generateAccessToken(userWithId());

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void decode_wrongIssuer_isRejected() {
        Instant now = Instant.now();
        String token = encode("another-issuer", now, now.plusSeconds(900));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    private User userWithId() {
        User user = User.create("user@example.test", "unused-password-hash");
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }

    private String encode(String issuer, Instant issuedAt, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(UUID.randomUUID().toString())
                .issuer(issuer)
                .claim("role", "USER")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();
        return encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims
        )).getTokenValue();
    }
}
