package com.finflow.transaction_service.lab.case07;

import com.finflow.transaction_service.AbstractIntegrationTest;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.payment.stripe.CheckoutSession;
import com.finflow.transaction_service.payment.stripe.CreateCheckoutSession;
import com.finflow.transaction_service.payment.stripe.StripeCheckoutGateway;
import com.finflow.transaction_service.payment.stripe.StripeSdkCheckoutGateway;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "finflow.lab.refresh-interval-ms=3600000",
        "finflow.lab.invariant-interval-ms=3600000"
})
@ActiveProfiles({"test", "lab"})
class Case07LabIntegrationTest extends AbstractIntegrationTest {

    @MockitoBean
    private StripeSdkCheckoutGateway stripe;

    @Autowired
    private StripeCheckoutGateway gateway;

    @Autowired
    private LabBreakpoints breakpoints;

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    private final AtomicBoolean connectionHeld = new AtomicBoolean();

    @AfterEach
    void reset() {
        breakpoints.reset();
        gateway.createCheckoutSession(command());
    }

    @Test
    void inProductionStripeIsCalledWithoutADatabaseTransaction() {
        stubStripe();

        gateway.createCheckoutSession(command());

        assertThat(connectionHeld).isFalse();
    }

    @Test
    void callInsideTxHoldsAConnectionDuringTheCall() {
        breakpoints.set(Case07NetworkBreakpoints.CALL_INSIDE_TX, "on");
        stubStripe();

        gateway.createCheckoutSession(command());

        assertThat(connectionHeld).isTrue();
    }

    @Test
    void noCircuitBreakerDisablesTheBreakerUntilSwitchedOff() {
        stubStripe();
        CircuitBreaker breaker = circuitBreakers.circuitBreaker(StripeSdkCheckoutGateway.CHECKOUT_POLICY);

        breakpoints.set(Case07NetworkBreakpoints.NO_CIRCUIT_BREAKER, "on");
        gateway.createCheckoutSession(command());
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.DISABLED);

        breakpoints.set(Case07NetworkBreakpoints.NO_CIRCUIT_BREAKER, "off");
        gateway.createCheckoutSession(command());
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    private void stubStripe() {
        when(stripe.createCheckoutSession(any())).thenAnswer(invocation -> {
            connectionHeld.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new CheckoutSession("cs_test", "http://fake/pay/cs_test", null);
        });
    }

    private static CreateCheckoutSession command() {
        return new CreateCheckoutSession(UUID.randomUUID(), 1000, "USD", "key-" + UUID.randomUUID());
    }
}
