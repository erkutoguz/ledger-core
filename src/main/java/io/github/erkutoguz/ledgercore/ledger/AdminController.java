package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.ledger.dto.ReverseRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LedgerService ledgerService;
    private final StatementService statementService;

    public AdminController(LedgerService ledgerService, StatementService statementService) {
        this.ledgerService = ledgerService;
        this.statementService = statementService;
    }

    @PostMapping("/journal-entries/{journalEntryId}/reverse")
    @ResponseStatus(HttpStatus.CREATED)
    public ReversalResult reverse(
            @RequestHeader("X-User-Id") UUID adminUserId,
            @PathVariable UUID journalEntryId,
            @Valid @RequestBody(required = false) ReverseRequest request
    ) {
        String description = request != null ? request.description() : null;
        return ledgerService.reverse(adminUserId, journalEntryId, description);
    }

    @GetMapping("/accounts/{accountId}/reconcile")
    public ReconciliationResult reconcile(@PathVariable UUID accountId) {
        return statementService.reconcileAccount(accountId);
    }
}