package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.UnauthorizedException;
import io.github.erkutoguz.ledgercore.idempotency.IdempotencyService;
import io.github.erkutoguz.ledgercore.ledger.dto.DepositRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.TransferRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.WithdrawRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class LedgerController {

    private final LedgerService ledgerService;
    private final StatementService statementService;
    private final IdempotencyService idempotencyService;

    public LedgerController(LedgerService ledgerService, StatementService statementService, IdempotencyService idempotencyService) {
        this.ledgerService = ledgerService;
        this.statementService = statementService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping("/ledger/deposits")
    public ResponseEntity<String> deposit(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody DepositRequest request
    ) {
        UUID userId = extractUserId(jwt);
        return idempotencyService.execute(
                userId,
                idempotencyKey,
                JournalEntryType.DEPOSIT.name(),
                request,
                HttpStatus.CREATED,
                () -> {
                    LedgerTransactionResult result = ledgerService.deposit(
                            userId,
                            request.targetAccountId(),
                            request.amount(),
                            request.description()
                    );
                    return new IdempotencyService.IdempotentResult<>(result, result.journalEntryId());
                }
        );
    }

    @PostMapping("/ledger/withdrawals")
    public ResponseEntity<String> withdraw(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody WithdrawRequest request
    ) {
        UUID userId = extractUserId(jwt);
        return idempotencyService.execute(
                userId,
                idempotencyKey,
                JournalEntryType.WITHDRAW.name(),
                request,
                HttpStatus.CREATED,
                () -> {
                    LedgerTransactionResult result = ledgerService.withdraw(
                            userId,
                            request.sourceAccountId(),
                            request.amount(),
                            request.description()
                    );
                    return new IdempotencyService.IdempotentResult<>(result, result.journalEntryId());
                }
        );
    }

    @PostMapping("/ledger/transfers")
    public ResponseEntity<String> transfer(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request
    ) {
        UUID userId = extractUserId(jwt);
        return idempotencyService.execute(
                userId,
                idempotencyKey,
                JournalEntryType.TRANSFER.name(),
                request,
                HttpStatus.CREATED,
                () -> {
                    LedgerTransactionResult result = ledgerService.transfer(
                            userId,
                            request.sourceAccountId(),
                            request.targetAccountId(),
                            request.amount(),
                            request.description()
                    );
                    return new IdempotencyService.IdempotentResult<>(result, result.journalEntryId());
                }
        );
    }

    @GetMapping("/accounts/{accountId}/statement")
    public StatementPage getStatement(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID accountId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit
    ) {
        UUID userId = extractUserId(jwt);
        return statementService.getStatement(userId, accountId, cursor, limit);
    }

    private UUID extractUserId(Jwt jwt) {
        String subject = jwt != null ? jwt.getSubject() : null;
        if (subject == null || subject.isBlank()) {
            throw new UnauthorizedException("Invalid token subject");
        }
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException ex) {
            throw new UnauthorizedException("Invalid token subject");
        }
    }
}
