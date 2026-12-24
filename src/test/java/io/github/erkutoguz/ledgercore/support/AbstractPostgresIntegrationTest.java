package io.github.erkutoguz.ledgercore.support;

import io.github.erkutoguz.ledgercore.account.AccountType;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

@SpringBootTest
@ActiveProfiles("dev")
public abstract class AbstractPostgresIntegrationTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("postgres:17-alpine")
    );

    static {
        POSTGRES.start();
    }

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    protected static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
    }

    @BeforeEach
    protected final void cleanTestData() {
        jdbcTemplate.execute("""
                TRUNCATE TABLE
                    refresh_tokens,
                    idempotency_keys,
                    postings,
                    journal_entries,
                    accounts,
                    users
                CASCADE
                """);
    }

    protected final UUID createUser(String email) {
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO users (email, password_hash)
                VALUES (?, ?)
                RETURNING id
                """,
                UUID.class,
                email,
                "test-password-hash"
        );
    }

    protected final UUID createWallet(UUID userId, String currency) {
        return createAccount(userId, AccountType.USER_WALLET, currency, false);
    }

    protected final UUID createExternalClearingAccount(String currency) {
        return createAccount(null, AccountType.EXTERNAL_CLEARING, currency, true);
    }

    protected final UUID createFeeRevenueAccount(String currency) {
        return createAccount(null, AccountType.FEE_REVENUE, currency, false);
    }

    private UUID createAccount(UUID userId, AccountType accountType, String currency, boolean allowNegative) {
        return jdbcTemplate.queryForObject(
                """
                INSERT INTO accounts (user_id, account_type, currency, allow_negative)
                VALUES (?, ?, ?, ?)
                RETURNING id
                """,
                UUID.class,
                userId,
                accountType.name(),
                currency,
                allowNegative
        );
    }
}
