package io.github.erkutoguz.ledgercore.security;

import io.github.erkutoguz.ledgercore.auth.User;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class JwtService {

    private final JwtProperties properties;
    private final JwtEncoder encoder;

    public JwtService(JwtProperties properties, JwtEncoder encoder) {
        this.properties = properties;
        this.encoder = encoder;
    }

    public String generateAccessToken(User user) {
        if (user == null || user.getId() == null || user.getRole() == null) {
            throw new InvalidArgumentException("User, id and role must not be null");
        }

        Instant now  = Instant.now();
        Instant expiresAt = now.plus(properties.accessTokenExpiration());

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getId().toString())
                .issuer(properties.issuer())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("role", user.getRole().name())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long getAccessTokenExpirationSeconds() {
        return properties.accessTokenExpiration().toSeconds();
    }
}
