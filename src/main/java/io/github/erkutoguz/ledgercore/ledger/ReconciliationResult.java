package io.github.erkutoguz.ledgercore.ledger;

import java.util.UUID;

public record ReconciliationResult(
        UUID accountId,
        String currency,
        long storedBalance,
        long calculatedBalance,
        long difference,
        boolean balanced
) {
}