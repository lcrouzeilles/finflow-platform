package com.finflow.transaction_service.lab.case09;

import com.finflow.transaction_service.cache.RedisAvailability;
import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.ledger.movements.KeysetMovementQuery;
import com.finflow.transaction_service.ledger.movements.MovementQuery;
import com.finflow.transaction_service.ledger.movements.MovementService;
import com.finflow.transaction_service.service.AccountService;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

/**
 * Case 9 (performance): a listing that gets slower every month.
 *
 * <ul>
 *   <li>{@code movements.pagination=offset}: pages found with OFFSET, which
 *       reads and throws away every row before the page.</li>
 *   <li>{@code movements.n-plus-1}: the counterpart of each row is fetched
 *       with one more query per row.</li>
 *   <li>{@code movements.index-dropped}: the composite index is dropped (and
 *       created again when switched off), so every page sorts the table.</li>
 *   <li>{@code movements.cache-off}: the first page is never cached.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case09Lab {

    static final String PAGINATION = "movements.pagination";
    static final String N_PLUS_1 = "movements.n-plus-1";
    static final String INDEX_DROPPED = "movements.index-dropped";
    static final String CACHE_OFF = "movements.cache-off";

    @Bean
    LabBreakpoint pagination() {
        return LabBreakpoint.select(PAGINATION, 9,
                "Cómo se pagina el listado de movimientos: keyset (cursor, producción) u offset (OFFSET N).",
                "keyset", "keyset", "offset");
    }

    @Bean
    LabBreakpoint nPlusOne() {
        return LabBreakpoint.toggle(N_PLUS_1, 9,
                "La contraparte de cada movimiento se busca con una consulta más por fila (N+1).");
    }

    @Bean
    LabBreakpoint indexDropped() {
        return LabBreakpoint.toggle(INDEX_DROPPED, 9,
                "Borra el índice (cuenta, fecha, id) de los asientos; al apagarlo se vuelve a crear.");
    }

    @Bean
    LabBreakpoint cacheOff() {
        return LabBreakpoint.toggle(CACHE_OFF, 9, "La primera página de movimientos nunca se cachea en Redis.");
    }

    @Bean
    LabPreset case9SlowListing() {
        return new LabPreset("case-9-slow-listing", "Offset, N+1, sin índice y sin caché",
                Map.of(PAGINATION, "offset", N_PLUS_1, "on", INDEX_DROPPED, "on", CACHE_OFF, "on"));
    }

    @Bean
    LabInvariant slowMovementPages(LabMovementQuery query) {
        return new LabInvariant("slow_movement_pages", 9,
                "Páginas de movimientos que tardaron más de 500 ms en el último minuto",
                jdbc -> query.slowPagesInLastMinute());
    }

    @Bean
    @Primary
    LabMovementQuery labMovementQuery(KeysetMovementQuery production, LabBreakpoints breakpoints, JdbcTemplate jdbc) {
        return new LabMovementQuery(production, breakpoints, jdbc);
    }

    @Bean
    @Primary
    MovementService labMovementService(
            AccountService accountService,
            MovementQuery query,
            CacheManager cacheManager,
            RedisAvailability redisAvailability,
            LabBreakpoints breakpoints
    ) {
        return new MovementService(accountService, query, cacheManager, redisAvailability) {
            @Override
            protected boolean cacheEnabled() {
                return !breakpoints.isOn(CACHE_OFF);
            }
        };
    }
}
