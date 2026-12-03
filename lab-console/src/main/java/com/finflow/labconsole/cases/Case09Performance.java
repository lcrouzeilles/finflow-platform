package com.finflow.labconsole.cases;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.scenario.Scenario;
import com.finflow.labconsole.scenario.ScenarioContext;
import com.finflow.labconsole.traffic.CoreTrafficActions;
import com.finflow.labconsole.traffic.TrafficAction;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Case 9 (performance): an account with a long history, paged deep. */
@Configuration
public class Case09Performance {

    static final int HISTORY = 100_000;
    static final int PAGE = 200;
    static final int PAGES = 40;
    static final long PAGE_BUDGET_MS = 100;

    /** What an app does on every visit: the first page of movements. */
    @Bean
    TrafficAction readMovementsAction() {
        return CoreTrafficActions.action("read-movements", 2, pool -> pool.api().call(HttpMethod.GET,
                "/accounts/" + pool.any() + "/movements", null, Map.of()));
    }

    @Bean
    Scenario deepPages() {
        return new Scenario() {
            @Override
            public String id() {
                return "case9-deep-pages";
            }

            @Override
            public int labCase() {
                return 9;
            }

            @Override
            public String title() {
                return "Cuarenta páginas de un historial de 100.000 movimientos";
            }

            @Override
            public String description() {
                return "Crea una cuenta con 100.000 movimientos y recorre 40 páginas de 200 siguiendo el cursor, "
                        + "midiendo cada una. Correcto: 9 de cada 10 tardan menos de 100 ms y la última cuesta lo mismo "
                        + "que la primera.";
            }

            @Override
            public String brokenPreset() {
                return "case-9-slow-listing";
            }

            @Override
            public List<String> breakpoints() {
                return List.of("movements.pagination", "movements.n-plus-1", "movements.index-dropped",
                        "movements.cache-off");
            }

            @Override
            public void run(ScenarioContext context) {
                UUID account = context.fundedAccount(BigDecimal.ZERO);
                long seedStart = System.currentTimeMillis();
                context.lab().post("/lab/movements/seed", Map.of("accountId", account, "entries", HISTORY));
                context.log("Historial de %,d movimientos creado en %d ms", HISTORY,
                        System.currentTimeMillis() - seedStart);

                // Warm-up: the first query after a bulk insert pays for planning and cold pages.
                context.api().call(HttpMethod.GET, "/accounts/" + account + "/movements?limit=" + PAGE, null, Map.of());

                List<Long> times = new ArrayList<>();
                String cursor = null;
                for (int page = 1; page <= PAGES; page++) {
                    String path = "/accounts/" + account + "/movements?limit=" + PAGE
                            + (cursor == null ? "" : "&cursor=" + cursor);
                    ApiCall call = ScenarioContext.require(context.api().call(HttpMethod.GET, path, null, Map.of()),
                            "page " + page);
                    times.add(call.millis());
                    if (page == 1 || page % 10 == 0) {
                        context.log("Página %2d: %4d ms", page, call.millis());
                    }
                    cursor = call.body().path("nextCursor").asString(null);
                    if (cursor == null) {
                        break;
                    }
                }
                long first = times.getFirst();
                long last = times.getLast();
                List<Long> sorted = times.stream().sorted().toList();
                long p90 = sorted.get((int) Math.ceil(sorted.size() * 0.9) - 1);
                context.log("p90 de las páginas: %d ms", p90);
                context.check("9 de cada 10 páginas tardan menos de " + PAGE_BUDGET_MS + " ms", p90 < PAGE_BUDGET_MS,
                        "p90 " + p90 + " ms");
                context.check("la última página cuesta como la primera", last < Math.max(3 * first, 50),
                        "primera " + first + " ms, última " + last + " ms");
            }
        };
    }
}
