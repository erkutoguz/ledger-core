package io.github.erkutoguz.ledgercore.ledger;

import java.time.Instant;
import java.util.UUID;

public record StatementItem(
        UUID postingId,
        UUID journalEntryId,
        JournalEntryType entryType,
        PostingDirection direction,
        long amount,
        String description,
        UUID referenceId,
        Instant createdAt
) {
}