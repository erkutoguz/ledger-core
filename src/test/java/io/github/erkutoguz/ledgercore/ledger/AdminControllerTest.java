package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.GlobalExceptionHandler;
import io.github.erkutoguz.ledgercore.common.ratelimit.RateLimitConfig;
import io.github.erkutoguz.ledgercore.common.ratelimit.RateLimitService;
import io.github.erkutoguz.ledgercore.security.RestAccessDeniedHandler;
import io.github.erkutoguz.ledgercore.security.RestAuthenticationEntryPoint;
import io.github.erkutoguz.ledgercore.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminController.class)
@Import({GlobalExceptionHandler.class, SecurityConfig.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, RateLimitConfig.class})
class AdminControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LedgerService ledgerService;

    @MockitoBean
    private StatementService statementService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private RateLimitService rateLimitService;

    @Test
    void reverse_userRole_returns403() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID journalEntryId = UUID.randomUUID();

        mockMvc.perform(post("/api/admin/journal-entries/{journalEntryId}/reverse", journalEntryId)
                        .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "USER"))
                                .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("Access denied"))
                .andExpect(jsonPath("$.instance").value("/api/admin/journal-entries/" + journalEntryId + "/reverse"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());

        verifyNoInteractions(ledgerService, statementService);
    }

    @Test
    void reverse_adminRole_returns201() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID journalEntryId = UUID.randomUUID();
        UUID reversalId = UUID.randomUUID();
        when(ledgerService.reverse(userId, journalEntryId, "reversal"))
                .thenReturn(new ReversalResult(reversalId, journalEntryId, "USD", 2, Instant.now()));

        mockMvc.perform(post("/api/admin/journal-entries/{journalEntryId}/reverse", journalEntryId)
                        .with(jwt().jwt(j -> j.subject(userId.toString()).claim("role", "ADMIN"))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"reversal"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.journalEntryId").value(reversalId.toString()))
                .andExpect(jsonPath("$.originalJournalEntryId").value(journalEntryId.toString()))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.reversedPostingCount").value(2));

        verify(ledgerService).reverse(userId, journalEntryId, "reversal");
    }
}
