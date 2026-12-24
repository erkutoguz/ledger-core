package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.UnauthorizedException;
import io.github.erkutoguz.ledgercore.ledger.dto.ReverseRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID journalEntryId,
            @Valid @RequestBody(required = false) ReverseRequest request
    ) {
        UUID userId = extractUserId(jwt);
        String description = request != null ? request.description() : null;
        return ledgerService.reverse(userId, journalEntryId, description);
    }

    @GetMapping("/accounts/{accountId}/reconcile")
    public ReconciliationResult reconcile(@PathVariable UUID accountId) {
        return statementService.reconcileAccount(accountId);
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