package io.github.erkutoguz.ledgercore.idempotency;

import io.github.erkutoguz.ledgercore.account.AccountRepository;
import io.github.erkutoguz.ledgercore.ledger.JournalEntryRepository;
import io.github.erkutoguz.ledgercore.ledger.PostingRepository;
import io.github.erkutoguz.ledgercore.ledger.dto.DepositRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.WithdrawRequest;
import io.github.erkutoguz.ledgercore.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class IdempotencyIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JournalEntryRepository journalEntryRepository;

    @Autowired
    private PostingRepository postingRepository;

    @Autowired
    private IdempotencyRepository idempotencyRepository;

    private UUID userId;
    private UUID walletId;
    private UUID clearingId;

    @BeforeEach
    void createFixture() {
        userId = createUser("idempotency@example.test");
        walletId = createWallet(userId, "USD");
        clearingId = createExternalClearingAccount("USD");
    }

    @Test
    void sameKeyAndPayload_replaysResponseWithoutExtraPostings() throws Exception {
        DepositRequest payload = new DepositRequest(walletId, 100, "deposit");
        MockHttpServletResponse first = postLedger("deposits", "replay-key", payload)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse();

        MockHttpServletResponse replay = postLedger("deposits", "replay-key", payload)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse();

        assertThat(replay.getStatus()).isEqualTo(first.getStatus());
        // JSONB may normalize whitespace and object-property order.
        assertThat(objectMapper.readTree(replay.getContentAsString()))
                .isEqualTo(objectMapper.readTree(first.getContentAsString()));
        assertThat(journalEntryRepository.count()).isEqualTo(1);
        assertThat(postingRepository.count()).isEqualTo(2);
        assertThat(idempotencyRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(walletId).orElseThrow().getBalance()).isEqualTo(100);
        assertThat(accountRepository.findById(clearingId).orElseThrow().getBalance()).isEqualTo(-100);
    }

    @ParameterizedTest
    @ValueSource(strings = {"payload", "operation"})
    void sameKeyWithDifferentRequest_returns409ProblemDetail(String mismatch) throws Exception {
        postLedger("deposits", "conflict-key", new DepositRequest(walletId, 100, "deposit"))
                .andExpect(status().isCreated());

        ResultActions conflicting = mismatch.equals("operation")
                ? postLedger("withdrawals", "conflict-key", new WithdrawRequest(walletId, 100, "deposit"))
                : postLedger("deposits", "conflict-key", new DepositRequest(walletId, 200, "deposit"));

        conflicting.andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Idempotency-Key reused with a different request payload"));

        assertThat(journalEntryRepository.count()).isEqualTo(1);
        assertThat(postingRepository.count()).isEqualTo(2);
        assertThat(idempotencyRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(walletId).orElseThrow().getBalance()).isEqualTo(100);
    }

    @ParameterizedTest
    @MethodSource("invalidHeaders")
    void invalidHeader_returns400ProblemDetailWithoutWrites(String key) throws Exception {
        postLedger("deposits", key, new DepositRequest(walletId, 100, "deposit"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(key != null && key.length() > 128
                        ? "Idempotency-Key must not exceed 128 characters"
                        : "Idempotency-Key header is required"));

        assertThat(idempotencyRepository.count()).isZero();
        assertThat(journalEntryRepository.count()).isZero();
        assertThat(postingRepository.count()).isZero();
        assertThat(accountRepository.findById(walletId).orElseThrow().getBalance()).isZero();
    }

    static Stream<String> invalidHeaders() {
        return Stream.of(null, "", " ", "k".repeat(129));
    }

    @Test
    void failedBusinessOperation_rollsBackKeyAndAllowsRetry() throws Exception {
        WithdrawRequest withdrawal = new WithdrawRequest(walletId, 100, "withdrawal");

        postLedger("withdrawals", "retry-key", withdrawal)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Insufficient balance for account " + walletId));

        assertThat(idempotencyRepository.findByUserIdAndIdempotencyKey(userId, "retry-key")).isEmpty();
        assertThat(journalEntryRepository.count()).isZero();
        assertThat(postingRepository.count()).isZero();
        assertThat(accountRepository.findById(walletId).orElseThrow().getBalance()).isZero();

        postLedger("deposits", "funding-key", new DepositRequest(walletId, 100, "fund wallet"))
                .andExpect(status().isCreated());

        postLedger("withdrawals", "retry-key", withdrawal)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(100));

        assertThat(idempotencyRepository.findByUserIdAndIdempotencyKey(userId, "retry-key").orElseThrow()
                .getStatus()).isEqualTo(IdempotencyKeyStatus.COMPLETED);
        assertThat(idempotencyRepository.count()).isEqualTo(2);
        assertThat(journalEntryRepository.count()).isEqualTo(2);
        assertThat(postingRepository.count()).isEqualTo(4);
        assertThat(accountRepository.findById(walletId).orElseThrow().getBalance()).isZero();
        assertThat(accountRepository.findById(clearingId).orElseThrow().getBalance()).isZero();
    }

    @Test
    void concurrentDuplicates_applyBalanceChangeOnce() throws Exception {
        DepositRequest payload = new DepositRequest(walletId, 100, "concurrent deposit");
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<MockHttpServletResponse> duplicateRequest = () -> {
            start.await(30, TimeUnit.SECONDS);
            return postLedger("deposits", "concurrent-key", payload)
                    .andExpect(status().isCreated())
                    .andReturn().getResponse();
        };
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<MockHttpServletResponse> first = executor.submit(duplicateRequest);
            Future<MockHttpServletResponse> second = executor.submit(duplicateRequest);
            MockHttpServletResponse firstResponse = first.get(30, TimeUnit.SECONDS);
            MockHttpServletResponse secondResponse = second.get(30, TimeUnit.SECONDS);

            assertThat(objectMapper.readTree(secondResponse.getContentAsString()))
                    .isEqualTo(objectMapper.readTree(firstResponse.getContentAsString()));
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(journalEntryRepository.count()).isEqualTo(1);
        assertThat(postingRepository.count()).isEqualTo(2);
        assertThat(idempotencyRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(walletId).orElseThrow().getBalance()).isEqualTo(100);
        assertThat(accountRepository.findById(clearingId).orElseThrow().getBalance()).isEqualTo(-100);
    }

    private ResultActions postLedger(String operation, String key, Object payload) throws Exception {
        var request = post("/api/ledger/" + operation)
                .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payload));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mockMvc.perform(request);
    }
}
