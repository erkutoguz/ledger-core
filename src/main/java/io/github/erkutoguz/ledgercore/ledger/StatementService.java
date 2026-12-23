package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.account.Account;
import io.github.erkutoguz.ledgercore.account.AccountRepository;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import io.github.erkutoguz.ledgercore.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class StatementService {

    private static final int MAX_PAGE_SIZE = 100;

    private final AccountRepository accountRepository;
    private final PostingRepository postingRepository;
    private final JournalEntryRepository journalEntryRepository;

    public StatementService(AccountRepository accountRepository,
                            PostingRepository postingRepository,
                            JournalEntryRepository journalEntryRepository) {
        this.accountRepository = accountRepository;
        this.postingRepository = postingRepository;
        this.journalEntryRepository = journalEntryRepository;
    }

    public StatementPage getStatement(UUID userId, UUID accountId, String cursor, int limit) {
        if (userId == null) {
            throw new InvalidArgumentException("User Id cannot be null");
        }
        if (accountId == null) {
            throw new InvalidArgumentException("Account Id cannot be null");
        }
        if (limit <= 0 || limit > MAX_PAGE_SIZE) {
            throw new InvalidArgumentException("Limit must be between 1 and " + MAX_PAGE_SIZE);
        }

        String currency = accountRepository.findCurrencyByIdAndUserId(accountId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));

        int fetchSize = limit + 1;
        List<Posting> fetched;
        if (cursor == null || cursor.isBlank()) {
            fetched = postingRepository.findStatementFirstPage(accountId, fetchSize);
        } else {
            StatementCursor decoded = StatementCursor.decode(cursor);
            fetched = postingRepository.findStatementNextPage(
                    accountId, decoded.createdAt(), decoded.id(), fetchSize
            );
        }

        boolean hasMore = fetched.size() > limit;
        List<Posting> pagePostings = hasMore ? fetched.subList(0, limit) : fetched;

        if (pagePostings.isEmpty()) {
            return new StatementPage(accountId, currency, List.of(), null, false);
        }

        List<UUID> entryIds = pagePostings.stream()
                .map(Posting::getJournalEntryId)
                .distinct()
                .toList();

        Map<UUID, JournalEntry> entriesById = journalEntryRepository.findAllById(entryIds).stream()
                .collect(Collectors.toMap(JournalEntry::getId, Function.identity()));

        List<StatementItem> items = pagePostings.stream()
                .map(posting -> toStatementItem(posting, entriesById))
                .toList();

        String nextCursor = null;
        if (hasMore) {
            Posting last = pagePostings.getLast();
            nextCursor = new StatementCursor(last.getCreatedAt(), last.getId()).encode();
        }

        return new StatementPage(accountId, currency, items, nextCursor, hasMore);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReconciliationResult reconcileAccount(UUID accountId) {
        if (accountId == null) {
            throw new InvalidArgumentException("Account Id cannot be null");
        }

        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));

        long storedBalance = account.getBalance();
        long calculatedBalance = postingRepository.calculateBalanceFromPostings(accountId);
        long difference = storedBalance - calculatedBalance;

        return new ReconciliationResult(
                account.getId(),
                account.getCurrency(),
                storedBalance,
                calculatedBalance,
                difference,
                difference == 0
        );
    }

    private StatementItem toStatementItem(Posting posting, Map<UUID, JournalEntry> entriesById) {
        JournalEntry entry = entriesById.get(posting.getJournalEntryId());
        if (entry == null) {
            throw new InvalidStateException("Journal Entry not found for posting: " + posting.getId());
        }
        return new StatementItem(
                posting.getId(),
                entry.getId(),
                entry.getEntryType(),
                posting.getDirection(),
                posting.getAmount(),
                entry.getDescription(),
                entry.getReferenceId(),
                posting.getCreatedAt()
        );
    }
}