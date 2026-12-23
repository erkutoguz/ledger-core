package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.ledger.dto.DepositRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.TransferRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.WithdrawRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class LedgerController {

    private final LedgerService ledgerService;
    private final StatementService statementService;

    public LedgerController(LedgerService ledgerService, StatementService statementService) {
        this.ledgerService = ledgerService;
        this.statementService = statementService;
    }

    @PostMapping("/ledger/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerTransactionResult deposit(
            @RequestHeader("X-User-Id") UUID userId,
            @Valid @RequestBody DepositRequest request
    ) {
        return ledgerService.deposit(userId, request.targetAccountId(), request.amount(), request.description());
    }

    @PostMapping("/ledger/withdrawals")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerTransactionResult withdraw(
            @RequestHeader("X-User-Id") UUID userId,
            @Valid @RequestBody WithdrawRequest request
    ) {
        return ledgerService.withdraw(userId, request.sourceAccountId(), request.amount(), request.description());
    }

    @PostMapping("/ledger/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerTransactionResult transfer(
            @RequestHeader("X-User-Id") UUID userId,
            @Valid @RequestBody TransferRequest request
    ) {
        return ledgerService.transfer(
                userId,
                request.sourceAccountId(),
                request.targetAccountId(),
                request.amount(),
                request.description()
        );
    }

    @GetMapping("/accounts/{accountId}/statement")
    public StatementPage getStatement(
            @RequestHeader("X-User-Id") UUID userId,
            @PathVariable UUID accountId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return statementService.getStatement(userId, accountId, cursor, limit);
    }
}
