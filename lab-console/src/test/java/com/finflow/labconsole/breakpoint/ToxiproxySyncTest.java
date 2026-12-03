package com.finflow.labconsole.breakpoint;

import com.finflow.labconsole.client.ToxiproxyClient;
import com.finflow.labconsole.client.TransactionServiceLabClient;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

class ToxiproxySyncTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final ToxiproxyClient toxiproxy = mock(ToxiproxyClient.class);
    private final ToxiproxySync sync = new ToxiproxySync(
            List.of(NetworkFault.latency("db.latency-ms", "postgres")),
            mock(TransactionServiceLabClient.class),
            toxiproxy);

    @Test
    void shouldCreateTheToxicWhenTheSliderMovesAwayFromZero() {
        when(toxiproxy.toxic("postgres", "lab-db.latency-ms")).thenReturn(Optional.empty());

        sync.sync(states("db.latency-ms", "500"));

        verify(toxiproxy).upsertToxic("postgres", "lab-db.latency-ms", "latency", "downstream",
                Map.of("latency", 500, "jitter", 50));
    }

    @Test
    void shouldLeaveAMatchingToxicAlone() {
        when(toxiproxy.toxic("postgres", "lab-db.latency-ms"))
                .thenReturn(Optional.of(json.readTree("{\"latency\":500,\"jitter\":50}")));

        sync.sync(states("db.latency-ms", "500"));

        verify(toxiproxy, never()).upsertToxic(anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test
    void shouldRemoveTheToxicWhenBackToZero() {
        when(toxiproxy.toxic("postgres", "lab-db.latency-ms"))
                .thenReturn(Optional.of(json.readTree("{\"latency\":500,\"jitter\":50}")));

        sync.sync(states("db.latency-ms", "0"));

        verify(toxiproxy).removeToxic("postgres", "lab-db.latency-ms");
    }

    @Test
    void shouldIgnoreFaultsTheServiceDoesNotDeclare() {
        sync.sync(states("other.breakpoint", "on"));

        verify(toxiproxy, never()).toxic(eq("postgres"), anyString());
    }

    private JsonNode states(String id, String value) {
        return json.readTree("[{\"id\":\"" + id + "\",\"value\":\"" + value + "\"}]");
    }
}
