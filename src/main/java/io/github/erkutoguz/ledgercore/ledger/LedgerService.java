package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.account.Account;
import io.github.erkutoguz.ledgercore.account.AccountRepository;
import io.github.erkutoguz.ledgercore.account.AccountType;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import io.github.erkutoguz.ledgercore.common.exception.ResourceNotFoundException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class LedgerService {
    private final AccountRepository accountRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final PostingRepository postingRepository;

    public LedgerService(AccountRepository accountRepository,
                         JournalEntryRepository journalEntryRepository,
                         PostingRepository postingRepository
    ) {
        this.accountRepository = accountRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.postingRepository = postingRepository;
    }

    @Transactional
    public LedgerTransactionResult deposit(UUID userId, UUID targetAccountId, long amount, String description) {
        validateBase(userId, targetAccountId, "Target Account Id", amount);

        String currency = findCurrencyForOwnedAccount(targetAccountId, userId);
        UUID clearingAccountId = findClearingAccountId(currency);

        List<Account> locked = accountRepository.findAllByIdInForUpdate(List.of(clearingAccountId, targetAccountId));
        Account clearingAccount = findInLocked(locked, clearingAccountId);
        Account targetAccount = findInLocked(locked, targetAccountId);

        JournalEntry savedEntry = postTwoLegEntry(
                JournalEntryType.DEPOSIT, clearingAccount, targetAccount, amount, currency, description, userId
        );

        return new LedgerTransactionResult(
                savedEntry.getId(),
                savedEntry.getEntryType(),
                savedEntry.getCurrency(),
                amount,
                targetAccount.getBalance(),
                savedEntry.getCreatedAt()
        );
    }

    @Transactional
    public LedgerTransactionResult withdraw(UUID userId, UUID sourceAccountId, long amount, String description) {
        validateBase(userId, sourceAccountId, "Source Account Id", amount);

        String currency = findCurrencyForOwnedAccount(sourceAccountId, userId);
        UUID clearingAccountId = findClearingAccountId(currency);

        List<Account> locked = accountRepository.findAllByIdInForUpdate(List.of(clearingAccountId, sourceAccountId));
        Account clearingAccount = findInLocked(locked, clearingAccountId);
        Account sourceAccount = findInLocked(locked, sourceAccountId);

        JournalEntry savedEntry = postTwoLegEntry(
                JournalEntryType.WITHDRAW, sourceAccount, clearingAccount, amount, currency, description, userId
        );

        return new LedgerTransactionResult(
                savedEntry.getId(),
                savedEntry.getEntryType(),
                savedEntry.getCurrency(),
                amount,
                sourceAccount.getBalance(),
                savedEntry.getCreatedAt()
        );
    }

    @Transactional
    public LedgerTransactionResult transfer(UUID userId, UUID sourceAccountId, UUID targetAccountId, long amount, String description) {
        validateBase(userId, sourceAccountId, "Source Account Id", amount);
        if (targetAccountId == null) {
            throw new InvalidArgumentException("Target Account Id cannot be null");
        }
        if (sourceAccountId.equals(targetAccountId)) {
            throw new InvalidArgumentException("Source and Target Account cannot be same");
        }

        String currency = findCurrencyForOwnedAccount(sourceAccountId, userId);

        List<Account> locked = accountRepository.findAllByIdInForUpdate(List.of(sourceAccountId, targetAccountId));
        Account sourceAccount = findInLocked(locked, sourceAccountId);
        Account targetAccount = findInLocked(locked, targetAccountId);

        JournalEntry savedEntry = postTwoLegEntry(
                JournalEntryType.TRANSFER, sourceAccount, targetAccount, amount, currency, description, userId
        );

        return new LedgerTransactionResult(
                savedEntry.getId(),
                savedEntry.getEntryType(),
                savedEntry.getCurrency(),
                amount,
                sourceAccount.getBalance(),
                savedEntry.getCreatedAt()
        );
    }

    @Transactional
    public ReversalResult reverse(UUID userId, UUID originalJournalEntryId, String description) {
        if (userId == null) {
            throw new InvalidArgumentException("User Id cannot be null");
        }
        if (originalJournalEntryId == null) {
            throw new InvalidArgumentException("Original Journal Entry cannot be null");
        }

        JournalEntry originalEntry = journalEntryRepository.findById(originalJournalEntryId)
                .orElseThrow(() -> new ResourceNotFoundException("Journal Entry not found: " + originalJournalEntryId));

        if(originalEntry.getEntryType() == JournalEntryType.REVERSAL) {
            throw new InvalidStateException("Reversal entry cannot be reversed");
        }

        if(journalEntryRepository.existsByReferenceId(originalJournalEntryId)) {
            throw new InvalidStateException("Journal entry has already been reversed: " + originalJournalEntryId);
        }

        List<Posting> originalPostings = postingRepository.findAllByJournalEntryId(originalJournalEntryId);
        if(originalPostings.isEmpty()) {
            throw new InvalidStateException("Journal Entry legs are empty");
        }

        List<UUID> accountIds = originalPostings.stream().map(Posting::getAccountId).distinct().toList();

        List<Account> lockedAccounts = accountRepository.findAllByIdInForUpdate(accountIds);

        JournalEntry reversalEntry = JournalEntry.create(JournalEntryType.REVERSAL, originalEntry.getId(), originalEntry.getCurrency(), description, userId);
        JournalEntry savedReversal = journalEntryRepository.save(reversalEntry);

        List<Posting> reversedPostings = originalPostings.stream().map(posting -> {
            Account account = findInLocked(lockedAccounts, posting.getAccountId());
            PostingDirection reversedDirection;
            long amount = posting.getAmount();

            if(posting.getDirection() == PostingDirection.DEBIT) {
                reversedDirection = PostingDirection.CREDIT;
                account.credit(amount);
            } else {
                reversedDirection = PostingDirection.DEBIT;
                account.debit(amount);
            }

            return Posting.create(savedReversal.getId(), account.getId(), reversedDirection, amount);

        }).toList();

        postingRepository.saveAll(reversedPostings);

        return new ReversalResult(savedReversal.getId(), originalEntry.getId(), savedReversal.getCurrency(), reversedPostings.size(), savedReversal.getCreatedAt());
    }

    private void validateBase(UUID userId, UUID accountId, String accountLabel, long amount) {
        if (userId == null) {
            throw new InvalidArgumentException("User Id cannot be null");
        }
        if (accountId == null) {
            throw new InvalidArgumentException(accountLabel + " cannot be null");
        }
        if (amount <= 0) {
            throw new InvalidArgumentException("Amount must be greater than 0");
        }
    }

    private String findCurrencyForOwnedAccount(UUID accountId, UUID userId) {
        return accountRepository.findCurrencyByIdAndUserId(accountId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
    }


    private UUID findClearingAccountId(String currency) {
        return accountRepository.findIdByAccountTypeAndCurrency(AccountType.EXTERNAL_CLEARING, currency)
                .orElseThrow(() -> new InvalidStateException(
                        "External clearing account not configured for currency: " + currency));
    }

    private JournalEntry postTwoLegEntry(
            JournalEntryType entryType,
            Account debitAccount,
            Account creditAccount,
            long amount,
            String currency,
            String description,
            UUID userId
    ) {
        if (!debitAccount.getCurrency().equals(creditAccount.getCurrency())) {
            throw new InvalidStateException("Currency mismatch between accounts");
        }

        debitAccount.debit(amount);
        creditAccount.credit(amount);

        JournalEntry savedEntry = journalEntryRepository.save(
                JournalEntry.create(entryType, null, currency, description, userId)
        );

        Posting debitPosting = Posting.create(savedEntry.getId(), debitAccount.getId(), PostingDirection.DEBIT, amount);
        Posting creditPosting = Posting.create(savedEntry.getId(), creditAccount.getId(), PostingDirection.CREDIT, amount);
        postingRepository.saveAll(List.of(debitPosting, creditPosting));

        return savedEntry;
    }

    private Account findInLocked(List<Account> lockedAccounts, UUID id) {
        return lockedAccounts.stream()
                .filter(a -> a.getId().equals(id))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + id));
    }

}
