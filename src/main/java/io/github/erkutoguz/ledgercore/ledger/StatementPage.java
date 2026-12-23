package io.github.erkutoguz.ledgercore.ledger;

import java.util.List;
import java.util.UUID;

public record StatementPage(
        UUID accountId,
        String currency,
        List<StatementItem> items,
        String nextCursor,
        boolean hasMore
) {
}