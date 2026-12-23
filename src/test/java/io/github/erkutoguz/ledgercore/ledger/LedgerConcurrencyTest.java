package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.account.Account;
import io.github.erkutoguz.ledgercore.account.AccountRepository;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import io.github.erkutoguz.ledgercore.support.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerConcurrencyTest extends AbstractPostgresIntegrationTest {

    private static final long TASK_TIMEOUT_SECONDS = 30;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JournalEntryRepository journalEntryRepository;

    @Test
    void concurrentDepositsAndWithdrawals_noLostUpdates() throws Exception {
        Fixture fixture = createFixture();
        ledgerService.deposit(fixture.firstUserId(), fixture.firstWalletId(), 1_000, "opening balance");

        List<Callable<Void>> operations = new ArrayList<>();
        for (int worker = 0; worker < 4; worker++) {
            operations.add(() -> {
                for (int i = 0; i < 10; i++) {
                    ledgerService.deposit(fixture.firstUserId(), fixture.firstWalletId(), 5, "concurrent deposit");
                }
                return null;
            });
            operations.add(() -> {
                for (int i = 0; i < 10; i++) {
                    ledgerService.withdraw(fixture.firstUserId(), fixture.firstWalletId(), 5, "concurrent withdrawal");
                }
                return null;
            });
        }

        runConcurrently(operations);

        assertThat(account(fixture.firstWalletId()).getBalance()).isEqualTo(1_000);
        assertThat(account(fixture.clearingId()).getBalance()).isEqualTo(-1_000);
        assertThat(journalEntryRepository.count()).isEqualTo(81);
    }

    @Test
    void concurrentOppositeTransfers_noDeadlockAndPreservesTotalBalance() throws Exception {
        Fixture fixture = createFixture();
        ledgerService.deposit(fixture.firstUserId(), fixture.firstWalletId(), 10_000, "first opening balance");
        ledgerService.deposit(fixture.secondUserId(), fixture.secondWalletId(), 10_000, "second opening balance");

        List<Callable<Void>> operations = new ArrayList<>();
        CyclicBarrier eachRoundStartsTogether = new CyclicBarrier(8);
        for (int worker = 0; worker < 4; worker++) {
            operations.add(() -> {
                for (int i = 0; i < 10; i++) {
                    if (i == 0) {
                        eachRoundStartsTogether.await(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    }
                    ledgerService.transfer(
                            fixture.firstUserId(), fixture.firstWalletId(), fixture.secondWalletId(), 10,
                            "first to second"
                    );
                }
                return null;
            });
            operations.add(() -> {
                for (int i = 0; i < 10; i++) {
                    if (i == 0) {
                        eachRoundStartsTogether.await(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    }
                    ledgerService.transfer(
                            fixture.secondUserId(), fixture.secondWalletId(), fixture.firstWalletId(), 10,
                            "second to first"
                    );
                }
                return null;
            });
        }

        runConcurrently(operations);

        long firstBalance = account(fixture.firstWalletId()).getBalance();
        long secondBalance = account(fixture.secondWalletId()).getBalance();
        assertThat(firstBalance + secondBalance).isEqualTo(20_000);
        assertThat(firstBalance).isEqualTo(10_000);
        assertThat(secondBalance).isEqualTo(10_000);
    }

    @Test
    void concurrentReverse_onlyOneSucceeds() throws Exception {
        Fixture fixture = createFixture();
        ledgerService.deposit(
                fixture.firstUserId(), fixture.firstWalletId(), 1_000, "fund wallet before withdrawal"
        );
        LedgerTransactionResult original = ledgerService.withdraw(
                fixture.firstUserId(), fixture.firstWalletId(), 1_000, "withdrawal to reverse"
        );

        List<Callable<ReverseAttempt>> operations = new ArrayList<>();
        for (int worker = 0; worker < 8; worker++) {
            operations.add(() -> {
                try {
                    ledgerService.reverse(fixture.firstUserId(), original.journalEntryId(), "concurrent reversal");
                    return ReverseAttempt.SUCCESS;
                } catch (InvalidStateException | DataIntegrityViolationException expectedConflict) {
                    return ReverseAttempt.EXPECTED_CONFLICT;
                }
            });
        }

        List<ReverseAttempt> results = runConcurrently(operations);

        assertThat(results).containsExactlyInAnyOrder(
                ReverseAttempt.SUCCESS,
                ReverseAttempt.EXPECTED_CONFLICT,
                ReverseAttempt.EXPECTED_CONFLICT,
                ReverseAttempt.EXPECTED_CONFLICT,
                ReverseAttempt.EXPECTED_CONFLICT,
                ReverseAttempt.EXPECTED_CONFLICT,
                ReverseAttempt.EXPECTED_CONFLICT,
                ReverseAttempt.EXPECTED_CONFLICT
        );
        assertThat(journalEntryRepository.findAll().stream()
                .filter(entry -> entry.getEntryType() == JournalEntryType.REVERSAL)
                .count()).isEqualTo(1);
        assertThat(account(fixture.firstWalletId()).getBalance()).isEqualTo(1_000);
        assertThat(account(fixture.clearingId()).getBalance()).isEqualTo(-1_000);
    }

    private <T> List<T> runConcurrently(List<? extends Callable<T>> operations) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(operations.size());
        CountDownLatch ready = new CountDownLatch(operations.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>(operations.size());

        try {
            for (Callable<T> operation : operations) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent test start");
                    }
                    return operation.call();
                }));
            }

            assertThat(ready.await(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<T> results = new ArrayList<>(futures.size());
            for (Future<T> future : futures) {
                results.add(future.get(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        }
    }

    private Fixture createFixture() {
        UUID firstUserId = createUser("first@example.test");
        UUID secondUserId = createUser("second@example.test");
        UUID firstWalletId = createWallet(firstUserId, "USD");
        UUID secondWalletId = createWallet(secondUserId, "USD");
        UUID clearingId = createExternalClearingAccount("USD");
        createFeeRevenueAccount("USD");
        return new Fixture(firstUserId, firstWalletId, secondUserId, secondWalletId, clearingId);
    }

    private Account account(UUID accountId) {
        return accountRepository.findById(accountId).orElseThrow();
    }

    private enum ReverseAttempt { SUCCESS, EXPECTED_CONFLICT }

    private record Fixture(
            UUID firstUserId,
            UUID firstWalletId,
            UUID secondUserId,
            UUID secondWalletId,
            UUID clearingId
    ) {}
}
