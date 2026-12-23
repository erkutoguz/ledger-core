package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.ResourceNotFoundException;
import io.github.erkutoguz.ledgercore.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatementServiceIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private StatementService statementService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private JournalEntryRepository journalEntryRepository;

    @MockitoSpyBean
    private PostingRepository postingRepository;

    @Test
    void getStatement_paginatesWithCursorWithoutDuplicatesOrGaps() {
        Fixture fixture = createFixture();
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 100, "deposit 1");
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 200, "deposit 2");
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 300, "deposit 3");

        List<UUID> expectedPostingIds = jdbcTemplate.queryForList(
                "SELECT id FROM postings WHERE account_id = ? ORDER BY created_at DESC, id DESC",
                UUID.class,
                fixture.walletId()
        );
        List<UUID> actualPostingIds = new ArrayList<>();
        String cursor = null;
        boolean hasMore;
        do {
            StatementPage page = statementService.getStatement(fixture.userId(), fixture.walletId(), cursor, 2);
            actualPostingIds.addAll(page.items().stream().map(StatementItem::postingId).toList());
            cursor = page.nextCursor();
            hasMore = page.hasMore();
        } while (hasMore);

        assertThat(actualPostingIds).containsExactlyElementsOf(expectedPostingIds);
        assertThat(actualPostingIds).doesNotHaveDuplicates();
    }

    @Test
    void getStatement_sameCreatedAt_usesIdAsTieBreaker() {
        Fixture fixture = createFixture();
        UUID entryId = insertJournalEntry(fixture.userId(), "same timestamp postings");
        Instant createdAt = Instant.parse("2025-06-15T12:34:56.123456Z");
        UUID firstId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID secondId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID thirdId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        insertPosting(firstId, entryId, fixture.walletId(), createdAt);
        insertPosting(secondId, entryId, fixture.walletId(), createdAt);
        insertPosting(thirdId, entryId, fixture.walletId(), createdAt);

        StatementPage firstPage = statementService.getStatement(
                fixture.userId(), fixture.walletId(), null, 2
        );
        StatementPage secondPage = statementService.getStatement(
                fixture.userId(), fixture.walletId(), firstPage.nextCursor(), 2
        );

        assertThat(firstPage.items())
                .extracting(StatementItem::postingId)
                .containsExactly(thirdId, secondId);
        assertThat(secondPage.items())
                .extracting(StatementItem::postingId)
                .containsExactly(firstId);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(secondPage.hasMore()).isFalse();
    }

    @Test
    void getStatement_otherUsersAccount_throwsResourceNotFound() {
        UUID ownerId = createUser("owner@example.test");
        UUID otherUserId = createUser("other@example.test");
        UUID ownerWalletId = createWallet(ownerId, "USD");

        assertThatThrownBy(() -> statementService.getStatement(otherUserId, ownerWalletId, null, 10))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void reconcileAccount_matchesStoredAndCalculatedBalance() {
        Fixture fixture = createFixture();
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 1_000, "initial deposit");
        ledgerService.withdraw(fixture.userId(), fixture.walletId(), 250, "withdrawal");

        ReconciliationResult result = statementService.reconcileAccount(fixture.walletId());

        assertThat(result.storedBalance()).isEqualTo(750);
        assertThat(result.calculatedBalance()).isEqualTo(750);
        assertThat(result.difference()).isZero();
        assertThat(result.balanced()).isTrue();
    }

    @Test
    void reconcileAccount_keepsRepeatableReadSnapshotDuringConcurrentDeposit() throws Exception {
        Fixture fixture = createFixture();
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 100, "opening deposit");

        CountDownLatch postingQueryReached = new CountDownLatch(1);
        CountDownLatch concurrentWriteCommitted = new CountDownLatch(1);
        AtomicBoolean pauseFirstCall = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (pauseFirstCall.compareAndSet(true, false)) {
                postingQueryReached.countDown();
                if (!concurrentWriteCommitted.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Concurrent deposit did not complete in time");
                }
            }
            return jdbcTemplate.queryForObject(
                    """
                    SELECT COALESCE(SUM(
                        CASE
                            WHEN direction = 'CREDIT' THEN amount
                            WHEN direction = 'DEBIT' THEN -amount
                        END
                    ), 0)
                    FROM postings
                    WHERE account_id = ?
                    """,
                    Long.class,
                    new Object[]{invocation.getArgument(0)}
            );
        }).when(postingRepository).calculateBalanceFromPostings(eq(fixture.walletId()));

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            var reconciliation = executor.submit(
                    () -> statementService.reconcileAccount(fixture.walletId())
            );
            assertThat(postingQueryReached.await(10, TimeUnit.SECONDS)).isTrue();

            ledgerService.deposit(fixture.userId(), fixture.walletId(), 50, "concurrent deposit");
            concurrentWriteCommitted.countDown();

            ReconciliationResult result = reconciliation.get(10, TimeUnit.SECONDS);
            assertThat(result.storedBalance()).isEqualTo(100);
            assertThat(result.calculatedBalance()).isEqualTo(100);
            assertThat(result.difference()).isZero();
            assertThat(result.balanced()).isTrue();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT balance FROM accounts WHERE id = ?", Long.class, fixture.walletId()
            )).isEqualTo(150);
        } finally {
            concurrentWriteCommitted.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private Fixture createFixture() {
        UUID userId = createUser("user@example.test");
        UUID walletId = createWallet(userId, "USD");
        createExternalClearingAccount("USD");
        createFeeRevenueAccount("USD");
        return new Fixture(userId, walletId);
    }

    private UUID insertJournalEntry(UUID userId, String description) {
        JournalEntry entry = journalEntryRepository.save(
                JournalEntry.create(JournalEntryType.DEPOSIT, null, "USD", description, userId)
        );
        return entry.getId();
    }

    private void insertPosting(UUID postingId, UUID entryId, UUID accountId, Instant createdAt) {
        jdbcTemplate.update(
                """
                INSERT INTO postings (id, journal_entry_id, account_id, direction, amount, created_at)
                VALUES (?, ?, ?, 'CREDIT', 1, ?)
                """,
                postingId,
                entryId,
                accountId,
                Timestamp.from(createdAt)
        );
    }

    private record Fixture(UUID userId, UUID walletId) {}
}
