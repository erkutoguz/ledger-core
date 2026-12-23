package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.account.Account;
import io.github.erkutoguz.ledgercore.account.AccountRepository;
import io.github.erkutoguz.ledgercore.common.exception.InsufficientBalanceException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import io.github.erkutoguz.ledgercore.support.AbstractPostgresIntegrationTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerServiceIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JournalEntryRepository journalEntryRepository;

    @Autowired
    private PostingRepository postingRepository;

    @Test
    void deposit_updatesBalancesAndCreatesBalancedPostings() {
        Fixture fixture = createFixture("USD");

        LedgerTransactionResult result = ledgerService.deposit(
                fixture.userId(), fixture.walletId(), 1_000, "initial deposit"
        );

        assertThat(account(fixture.walletId()).getBalance()).isEqualTo(1_000);
        assertThat(account(fixture.clearingId()).getBalance()).isEqualTo(-1_000);
        assertThat(result.balanceAfter()).isEqualTo(1_000);
        assertPostings(result.journalEntryId(), List.of(
                new ExpectedPosting(fixture.clearingId(), PostingDirection.DEBIT, 1_000),
                new ExpectedPosting(fixture.walletId(), PostingDirection.CREDIT, 1_000)
        ));
    }

    @Test
    void withdraw_updatesBalancesAndCreatesBalancedPostings() {
        Fixture fixture = createFixture("USD");
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 1_000, "initial deposit");

        LedgerTransactionResult result = ledgerService.withdraw(
                fixture.userId(), fixture.walletId(), 300, "cash withdrawal"
        );

        assertThat(account(fixture.walletId()).getBalance()).isEqualTo(700);
        assertThat(account(fixture.clearingId()).getBalance()).isEqualTo(-700);
        assertThat(result.balanceAfter()).isEqualTo(700);
        assertPostings(result.journalEntryId(), List.of(
                new ExpectedPosting(fixture.walletId(), PostingDirection.DEBIT, 300),
                new ExpectedPosting(fixture.clearingId(), PostingDirection.CREDIT, 300)
        ));
    }

    @Test
    void transfer_movesFundsBetweenAccountsAndMaintainsZeroSum() {
        Fixture fixture = createFixture("USD");
        UUID targetUserId = createUser("target@example.test");
        UUID targetWalletId = createWallet(targetUserId, "USD");
        ledgerService.deposit(fixture.userId(), fixture.walletId(), 1_000, "initial deposit");

        LedgerTransactionResult result = ledgerService.transfer(
                fixture.userId(), fixture.walletId(), targetWalletId, 250, "wallet transfer"
        );

        assertThat(account(fixture.walletId()).getBalance()).isEqualTo(750);
        assertThat(account(targetWalletId).getBalance()).isEqualTo(250);
        assertThat(result.balanceAfter()).isEqualTo(750);
        assertPostings(result.journalEntryId(), List.of(
                new ExpectedPosting(fixture.walletId(), PostingDirection.DEBIT, 250),
                new ExpectedPosting(targetWalletId, PostingDirection.CREDIT, 250)
        ));
    }

    @Test
    void reverse_createsReversalEntryAndRestoresBalances() {
        Fixture fixture = createFixture("USD");
        LedgerTransactionResult original = ledgerService.deposit(
                fixture.userId(), fixture.walletId(), 1_000, "initial deposit"
        );

        ReversalResult reversal = ledgerService.reverse(
                fixture.userId(), original.journalEntryId(), "reverse deposit"
        );

        assertThat(account(fixture.walletId()).getBalance()).isZero();
        assertThat(account(fixture.clearingId()).getBalance()).isZero();
        assertThat(reversal.originalJournalEntryId()).isEqualTo(original.journalEntryId());
        assertThat(reversal.reversedPostingCount()).isEqualTo(2);
        JournalEntry reversalEntry = journalEntryRepository.findById(reversal.journalEntryId()).orElseThrow();
        assertThat(reversalEntry.getEntryType()).isEqualTo(JournalEntryType.REVERSAL);
        assertThat(reversalEntry.getReferenceId()).isEqualTo(original.journalEntryId());
        assertBalancedEntry(reversal.journalEntryId());

        List<Posting> originalPostings = postingRepository.findAllByJournalEntryId(original.journalEntryId());
        List<Posting> reversalPostings = postingRepository.findAllByJournalEntryId(reversal.journalEntryId());
        assertThat(reversalPostings)
                .extracting(Posting::getAccountId)
                .containsExactlyInAnyOrderElementsOf(originalPostings.stream().map(Posting::getAccountId).toList());
        for (Posting originalPosting : originalPostings) {
            assertThat(reversalPostings)
                    .anySatisfy(reversalPosting -> {
                        assertThat(reversalPosting.getAccountId()).isEqualTo(originalPosting.getAccountId());
                        assertThat(reversalPosting.getAmount()).isEqualTo(originalPosting.getAmount());
                        assertThat(reversalPosting.getDirection()).isEqualTo(
                                originalPosting.getDirection() == PostingDirection.DEBIT
                                        ? PostingDirection.CREDIT
                                        : PostingDirection.DEBIT
                        );
                    });
        }
    }

    @Test
    void withdraw_insufficientBalance_throwsInsufficientBalanceException() {
        Fixture fixture = createFixture("USD");

        assertThatThrownBy(() -> ledgerService.withdraw(fixture.userId(), fixture.walletId(), 1, "too much"))
                .isInstanceOf(InsufficientBalanceException.class);

        assertThat(account(fixture.walletId()).getBalance()).isZero();
        assertThat(journalEntryRepository.count()).isZero();
        assertThat(postingRepository.count()).isZero();
    }

    @Test
    void transfer_sameSourceAndTarget_throwsInvalidArgument() {
        Fixture fixture = createFixture("USD");

        assertThatThrownBy(() -> ledgerService.transfer(
                fixture.userId(), fixture.walletId(), fixture.walletId(), 1, "self transfer"
        )).isInstanceOf(InvalidArgumentException.class);
    }

    @Test
    void transfer_currencyMismatch_throwsInvalidState() {
        Fixture fixture = createFixture("USD");
        UUID targetUserId = createUser("euro-target@example.test");
        UUID targetWalletId = createWallet(targetUserId, "EUR");

        assertThatThrownBy(() -> ledgerService.transfer(
                fixture.userId(), fixture.walletId(), targetWalletId, 1, "currency mismatch"
        )).isInstanceOf(InvalidStateException.class);

        assertThat(account(fixture.walletId()).getBalance()).isZero();
        assertThat(account(targetWalletId).getBalance()).isZero();
        assertThat(journalEntryRepository.count()).isZero();
    }

    @Test
    void reverse_alreadyReversedEntry_throwsInvalidState() {
        Fixture fixture = createFixture("USD");
        LedgerTransactionResult original = ledgerService.deposit(
                fixture.userId(), fixture.walletId(), 1_000, "initial deposit"
        );
        ledgerService.reverse(fixture.userId(), original.journalEntryId(), "first reversal");

        assertThatThrownBy(() -> ledgerService.reverse(
                fixture.userId(), original.journalEntryId(), "second reversal"
        )).isInstanceOf(InvalidStateException.class);
    }

    @Test
    void reverse_reversalEntry_throwsInvalidState() {
        Fixture fixture = createFixture("USD");
        LedgerTransactionResult original = ledgerService.deposit(
                fixture.userId(), fixture.walletId(), 1_000, "initial deposit"
        );
        ReversalResult reversal = ledgerService.reverse(
                fixture.userId(), original.journalEntryId(), "first reversal"
        );

        assertThatThrownBy(() -> ledgerService.reverse(
                fixture.userId(), reversal.journalEntryId(), "reverse the reversal"
        )).isInstanceOf(InvalidStateException.class);
    }

    @Test
    void postingsAndJournalEntries_updateOrDelete_rejectedByTrigger() {
        Fixture fixture = createFixture("USD");
        LedgerTransactionResult result = ledgerService.deposit(
                fixture.userId(), fixture.walletId(), 1_000, "immutable entry"
        );
        Posting posting = postingRepository.findAllByJournalEntryId(result.journalEntryId()).getFirst();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE postings SET amount = amount + 1 WHERE id = ?", posting.getId()
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM postings WHERE id = ?", posting.getId()
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE journal_entries SET description = ? WHERE id = ?", "changed", result.journalEntryId()
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM journal_entries WHERE id = ?", result.journalEntryId()
        )).isInstanceOf(DataAccessException.class);

        assertThat(journalEntryRepository.count()).isEqualTo(1);
        assertThat(postingRepository.count()).isEqualTo(2);
    }

    private Fixture createFixture(String currency) {
        UUID userId = createUser("user@example.test");
        UUID walletId = createWallet(userId, currency);
        UUID clearingId = createExternalClearingAccount(currency);
        createFeeRevenueAccount(currency);
        return new Fixture(userId, walletId, clearingId);
    }

    private Account account(UUID accountId) {
        return accountRepository.findById(accountId).orElseThrow();
    }

    private void assertBalancedEntry(UUID journalEntryId) {
        List<Posting> postings = postingRepository.findAllByJournalEntryId(journalEntryId);
        assertThat(postings).hasSize(2);
        long debits = postings.stream()
                .filter(posting -> posting.getDirection() == PostingDirection.DEBIT)
                .mapToLong(Posting::getAmount)
                .sum();
        long credits = postings.stream()
                .filter(posting -> posting.getDirection() == PostingDirection.CREDIT)
                .mapToLong(Posting::getAmount)
                .sum();
        assertThat(debits).isEqualTo(credits);
    }

    private void assertPostings(UUID journalEntryId, List<ExpectedPosting> expectedPostings) {
        List<Posting> postings = postingRepository.findAllByJournalEntryId(journalEntryId);
        assertThat(postings).hasSize(expectedPostings.size());
        for (ExpectedPosting expected : expectedPostings) {
            assertThat(postings)
                    .anySatisfy(posting -> {
                        assertThat(posting.getAccountId()).isEqualTo(expected.accountId());
                        assertThat(posting.getDirection()).isEqualTo(expected.direction());
                        assertThat(posting.getAmount()).isEqualTo(expected.amount());
                    });
        }
        assertBalancedEntry(journalEntryId);
    }

    private record ExpectedPosting(UUID accountId, PostingDirection direction, long amount) {}
    private record Fixture(UUID userId, UUID walletId, UUID clearingId) {}
}
