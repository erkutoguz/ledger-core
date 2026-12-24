package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.UnauthorizedException;
import io.github.erkutoguz.ledgercore.ledger.dto.DepositRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.TransferRequest;
import io.github.erkutoguz.ledgercore.ledger.dto.WithdrawRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody DepositRequest request
    ) {
        UUID userId = extractUserId(jwt);
        return ledgerService.deposit(userId, request.targetAccountId(), request.amount(), request.description());
    }

    @PostMapping("/ledger/withdrawals")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerTransactionResult withdraw(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody WithdrawRequest request
    ) {
        UUID userId = extractUserId(jwt);
        return ledgerService.withdraw(userId, request.sourceAccountId(), request.amount(), request.description());
    }

    @PostMapping("/ledger/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public LedgerTransactionResult transfer(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody TransferRequest request
    ) {
        UUID userId = extractUserId(jwt);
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
