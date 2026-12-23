package io.github.erkutoguz.ledgercore.ledger;

import java.time.Instant;
import java.util.UUID;

public record ReversalResult(
        UUID journalEntryId,
        UUID originalJournalEntryId,
        String currency,
        int reversedPostingCount,
        Instant createdAt
) {
}