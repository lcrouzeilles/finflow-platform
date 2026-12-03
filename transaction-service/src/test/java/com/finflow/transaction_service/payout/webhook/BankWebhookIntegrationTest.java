package com.finflow.transaction_service.payout.webhook;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.config.TestSecurityConfig;
import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.payout.BankPayoutResult;
import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.ExternalTransferRepository;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.payout.SagaOrchestrator;
import com.finflow.transaction_service.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static com.finflow.transaction_service.support.Concurrency.uniqueAccountNumber;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "finflow.bank.webhook-secret=" + BankWebhookIntegrationTest.SECRET,
        "finflow.saga.poll-interval-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestSecurityConfig.class)
class BankWebhookIntegrationTest extends AbstractIntegrationTest {

    static final String SECRET = "bank_whsec_test_only";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ExternalTransferService service;

    @Autowired
    private SagaOrchestrator orchestrator;

    @Autowired
    private ExternalTransferRepository transfers;

    @Autowired
    private AccountRepository accountRepository;

    @Test
    void aSignedReturnCompensatesOnceAndRedeliveriesAreIgnored() throws Exception {
        UUID payout = completedPayout();
        String body = webhook("evt-" + UUID.randomUUID(), "payout.returned", payout);

        send(body, sign(body, Instant.now())).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("APPLIED"));
        send(body, sign(body, Instant.now())).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("DUPLICATE"));

        assertThat(state(payout)).isEqualTo(ExternalTransfer.State.COMPENSATING);
    }

    @Test
    void aLatePaidCannotUndoAReturn() throws Exception {
        UUID payout = completedPayout();
        String returned = webhook("evt-" + UUID.randomUUID(), "payout.returned", payout);
        String latePaid = webhook("evt-" + UUID.randomUUID(), "payout.paid", payout);

        send(returned, sign(returned, Instant.now())).andExpect(status().isOk());
        send(latePaid, sign(latePaid, Instant.now()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        assertThat(state(payout)).isEqualTo(ExternalTransfer.State.COMPENSATING);
    }

    @Test
    void forgedAndStaleNotificationsAreRejected() throws Exception {
        UUID payout = completedPayout();
        String body = webhook("evt-" + UUID.randomUUID(), "payout.returned", payout);

        send(body, null).andExpect(status().isBadRequest());
        send(body, "t=" + Instant.now().getEpochSecond() + ",v1=" + "00".repeat(32)).andExpect(status().isBadRequest());
        send(body, sign(body, Instant.now().minusSeconds(3600))).andExpect(status().isBadRequest());

        assertThat(state(payout)).isEqualTo(ExternalTransfer.State.COMPLETED);
    }

    private ResultActions send(String body, String signature) throws Exception {
        var request = post("/webhooks/bank").contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) {
            request.header("Bank-Signature", signature);
        }
        return mockMvc.perform(request);
    }

    private UUID completedPayout() {
        UUID owner = UUID.randomUUID();
        Account account = new Account(uniqueAccountNumber(), "USD", owner);
        account.deposit(new BigDecimal("100.00"));
        UUID accountId = accountRepository.saveAndFlush(account).getId();
        ExternalTransfer started = service.start(owner, accountId, new BigDecimal("10.00"), "OTHER", "AR-1",
                "wh-" + UUID.randomUUID());
        while (orchestrator.runOneStep()) {
            // until no step is due
        }
        service.payoutResult(started.getId(), BankPayoutResult.paid("BANK-1"));
        return started.getId();
    }

    private ExternalTransfer.State state(UUID id) {
        return transfers.findById(id).orElseThrow().getState();
    }

    static String webhook(String eventId, String type, UUID payout) {
        return "{\"eventId\":\"" + eventId + "\",\"type\":\"" + type + "\",\"payoutId\":\"" + payout
                + "\",\"reason\":\"beneficiary account closed\"}";
    }

    static String sign(String body, Instant at) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        long t = at.getEpochSecond();
        return "t=" + t + ",v1=" + HexFormat.of().formatHex(mac.doFinal((t + "." + body).getBytes(StandardCharsets.UTF_8)));
    }
}
