package com.finflow.transaction_service.lab.case07;

import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.payment.stripe.CheckoutSession;
import com.finflow.transaction_service.payment.stripe.CreateCheckoutSession;
import com.finflow.transaction_service.payment.stripe.ProviderCheckoutSession;
import com.finflow.transaction_service.payment.stripe.StripeCheckoutGateway;
import com.finflow.transaction_service.payment.stripe.StripeSdkCheckoutGateway;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The production Stripe gateway with case 7's breakpoints (see {@link Case07NetworkBreakpoints}). */
class LabStripeCheckoutGateway implements StripeCheckoutGateway {

    private static final Logger log = LoggerFactory.getLogger(LabStripeCheckoutGateway.class);

    private final StripeSdkCheckoutGateway production;
    private final LabBreakpoints breakpoints;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final CircuitBreaker checkoutBreaker;

    LabStripeCheckoutGateway(
            StripeSdkCheckoutGateway production,
            LabBreakpoints breakpoints,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            CircuitBreakerRegistry circuitBreakers
    ) {
        this.production = production;
        this.breakpoints = breakpoints;
        this.jdbc = jdbc;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.checkoutBreaker = circuitBreakers.circuitBreaker(StripeSdkCheckoutGateway.CHECKOUT_POLICY);
    }

    @Override
    public CheckoutSession createCheckoutSession(CreateCheckoutSession command) {
        applyBreakerBreakpoint();
        if (!breakpoints.isOn(Case07NetworkBreakpoints.CALL_INSIDE_TX)) {
            return production.createCheckoutSession(command);
        }
        // BROKEN: a database connection is taken first and held for the
        // whole call to Stripe, as a call made inside a transaction does.
        return transactionTemplate.execute(status -> {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return production.createCheckoutSession(command);
        });
    }

    @Override
    public List<ProviderCheckoutSession> listCheckoutSessions(Instant from, Instant to) {
        return production.listCheckoutSessions(from, to);
    }

    @Override
    public Optional<ProviderCheckoutSession> findCheckoutSession(String sessionId) {
        return production.findCheckoutSession(sessionId);
    }

    /** BROKEN when on: the breaker never opens, so a dead Stripe is waited on every time. */
    private void applyBreakerBreakpoint() {
        boolean disable = breakpoints.isOn(Case07NetworkBreakpoints.NO_CIRCUIT_BREAKER);
        CircuitBreaker.State state = checkoutBreaker.getState();
        if (disable && state != CircuitBreaker.State.DISABLED) {
            log.warn("LAB: Stripe circuit breaker disabled (stripe.no-circuit-breaker)");
            checkoutBreaker.transitionToDisabledState();
        } else if (!disable && state == CircuitBreaker.State.DISABLED) {
            checkoutBreaker.transitionToClosedState();
        }
    }
}
