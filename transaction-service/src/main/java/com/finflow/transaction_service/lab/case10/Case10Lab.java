package com.finflow.transaction_service.lab.case10;

import com.finflow.transaction_service.config.CorrelationIdFilter;
import com.finflow.transaction_service.domain.outbox.OutboxEvent;
import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.lab.LabInvariant;
import com.finflow.transaction_service.lab.LabOnly;
import com.finflow.transaction_service.lab.LabPreset;
import com.finflow.transaction_service.service.OutboxTracePropagation;
import jakarta.servlet.Filter;
import org.slf4j.MDC;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Case 10 (observability): where did transfer 551 go?
 *
 * <ul>
 *   <li>{@code trace.drop-propagation}: the outbox publisher forgets the
 *       request's trace and correlation id. The Kafka send, the consumers and
 *       the bank call start traces of their own, and their logs carry no
 *       correlation id: the asynchronous half of a transfer can no longer be
 *       tied to its request.</li>
 *   <li>{@code logs.no-correlation}: request logs lose the correlation id.</li>
 * </ul>
 */
@LabOnly
@Configuration
public class Case10Lab {

    static final String DROP_PROPAGATION = "trace.drop-propagation";
    static final String NO_CORRELATION = "logs.no-correlation";

    private final AtomicLong untracedPublications = new AtomicLong();

    @Bean
    LabBreakpoint dropPropagation() {
        return LabBreakpoint.toggle(DROP_PROPAGATION, 10,
                "El relay del outbox no propaga el trace ni el correlation id: lo asíncrono queda desconectado del "
                        + "pedido original.");
    }

    @Bean
    LabBreakpoint noCorrelation() {
        return LabBreakpoint.toggle(NO_CORRELATION, 10, "Los logs de los pedidos dejan de llevar el correlation id.");
    }

    @Bean
    LabPreset case10Blind() {
        return new LabPreset("case-10-blind", "Sin propagación de trace ni correlation id",
                Map.of(DROP_PROPAGATION, "on", NO_CORRELATION, "on"));
    }

    @Bean
    LabInvariant untracedPublicationsInvariant() {
        return new LabInvariant("untraced_publications", 10,
                "Eventos publicados sin el trace ni el correlation id de su pedido",
                jdbc -> untracedPublications.get());
    }

    @Bean
    @Primary
    OutboxTracePropagation labOutboxTracePropagation(LabBreakpoints breakpoints) {
        return new OutboxTracePropagation() {
            @Override
            public String traceParent(OutboxEvent event) {
                if (breakpoints.isOn(DROP_PROPAGATION)) {
                    untracedPublications.incrementAndGet();
                    return null;
                }
                return super.traceParent(event);
            }

            @Override
            public String correlationId(OutboxEvent event) {
                return breakpoints.isOn(DROP_PROPAGATION) ? null : super.correlationId(event);
            }
        };
    }

    /** Runs right after CorrelationIdFilter and, when on, takes the id back out of the MDC. */
    @Bean
    FilterRegistrationBean<Filter> labNoCorrelationFilter(LabBreakpoints breakpoints) {
        FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>((request, response, chain) -> {
            if (breakpoints.isOn(NO_CORRELATION)) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            }
            chain.doFilter(request, response);
        });
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
