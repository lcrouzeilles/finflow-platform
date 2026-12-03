package com.finflow.labconsole.client;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class FinflowApiClientTest {

    @Test
    void shouldSignLikeStripe() {
        // RFC 4231 test case 2.
        assertThat(FinflowApiClient.hmacSha256Hex("Jefe", "what do ya want for nothing?"))
                .isEqualTo("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
    }

    @Test
    void shouldBuildAPaidCheckoutSessionEvent() {
        String payload = FinflowApiClient.paidSessionEvent("evt_1", "cs_1", "dep-1", 1050);

        JsonNode event = JsonMapper.builder().build().readTree(payload);
        assertThat(event.path("type").asString()).isEqualTo("checkout.session.completed");
        JsonNode session = event.path("data").path("object");
        assertThat(session.path("id").asString()).isEqualTo("cs_1");
        assertThat(session.path("amount_total").asLong()).isEqualTo(1050);
        assertThat(session.path("metadata").path("depositId").asString()).isEqualTo("dep-1");
        assertThat(session.path("payment_status").asString()).isEqualTo("paid");
    }
}
