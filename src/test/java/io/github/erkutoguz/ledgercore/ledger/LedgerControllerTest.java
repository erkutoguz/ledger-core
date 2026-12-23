package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.GlobalExceptionHandler;
import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import io.github.erkutoguz.ledgercore.common.exception.InvalidStateException;
import io.github.erkutoguz.ledgercore.common.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@WebMvcTest(LedgerController.class)
@Import(GlobalExceptionHandler.class)
class LedgerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LedgerService ledgerService;

    @MockitoBean
    private StatementService statementService;

    @Test
    void deposit_invalidBody_returns400() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        mockMvc.perform(post("/api/ledger/deposits")
                        .header("X-User-Id", userId)
                        .contentType("application/json")
                        .content("""
                                {"targetAccountId":"%s","amount":0}
                                """.formatted(accountId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("amount must be greater than 0"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verifyNoInteractions(ledgerService, statementService);
    }

    @Test
    void getStatement_invalidCursor_returns400() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(statementService.getStatement(eq(userId), eq(accountId), eq("%%%"), eq(20)))
                .thenThrow(new InvalidArgumentException("Invalid cursor"));

        mockMvc.perform(get("/api/accounts/{accountId}/statement", accountId)
                        .header("X-User-Id", userId)
                        .param("cursor", "%%%"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid cursor"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void getStatement_accountNotFound_returns404() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(statementService.getStatement(eq(userId), eq(accountId), eq(null), eq(20)))
                .thenThrow(new ResourceNotFoundException("Account not found"));

        mockMvc.perform(get("/api/accounts/{accountId}/statement", accountId)
                        .header("X-User-Id", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Account not found"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void withdraw_invalidState_returns409() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        when(ledgerService.withdraw(eq(userId), eq(accountId), eq(100L), eq("withdrawal")))
                .thenThrow(new InvalidStateException("Account cannot be debited"));

        mockMvc.perform(post("/api/ledger/withdrawals")
                        .header("X-User-Id", userId)
                        .contentType("application/json")
                        .content("""
                                {"sourceAccountId":"%s","amount":100,"description":"withdrawal"}
                                """.formatted(accountId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Account cannot be debited"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }
}
