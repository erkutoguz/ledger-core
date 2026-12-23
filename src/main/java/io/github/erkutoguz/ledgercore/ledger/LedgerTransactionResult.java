package io.github.erkutoguz.ledgercore.ledger;

import java.time.Instant;
import java.util.UUID;

public record LedgerTransactionResult(
        UUID journalEntryId,
        JournalEntryType entryType,
        String currency,
        long amount,
        long balanceAfter,
        Instant createdAt
) {}
