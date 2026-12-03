package com.finflow.transaction_service.payout;

import com.finflow.transaction_service.config.CorrelationIdFilter;
import com.finflow.transaction_service.domain.outbox.OutboxEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.slf4j.MDC;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * A transfer to another bank and the state of its saga. Every transition
 * is a method here, and each one only accepts the state it starts from, so
 * a late or repeated message cannot move a saga backwards.
 */
@Getter
@Entity
@Table(name = "external_transfers")
public class ExternalTransfer {

    public enum State { DEBITED, PAYOUT_REQUESTED, COMPLETED, COMPENSATING, FAILED }

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "source_account_id", nullable = false)
    private UUID sourceAccountId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "beneficiary_bank", nullable = false)
    private String beneficiaryBank;

    @Column(name = "beneficiary_account", nullable = false)
    private String beneficiaryAccount;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private State state;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "bank_reference")
    private String bankReference;

    @Column(name = "refunded_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal refundedAmount;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    /** W3C traceparent of the request that started the saga; its steps continue it. */
    @Column(name = "trace_parent", length = 55)
    private String traceParent;

    /** Correlation id of the request that started the saga, for its steps' logs. */
    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ExternalTransfer() {
    }

    /** A new saga whose first step, the debit, is committed with it. */
    public static ExternalTransfer debited(
            UUID id, UUID ownerId, UUID sourceAccountId, BigDecimal amount, String currency,
            String beneficiaryBank, String beneficiaryAccount, String idempotencyKey
    ) {
        ExternalTransfer transfer = new ExternalTransfer();
        Instant now = Instant.now();
        transfer.id = id;
        transfer.ownerId = ownerId;
        transfer.sourceAccountId = sourceAccountId;
        transfer.amount = amount;
        transfer.currency = currency;
        transfer.beneficiaryBank = beneficiaryBank;
        transfer.beneficiaryAccount = beneficiaryAccount;
        transfer.idempotencyKey = idempotencyKey;
        transfer.traceParent = OutboxEvent.currentTraceParent();
        transfer.correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        transfer.state = State.DEBITED;
        transfer.refundedAmount = BigDecimal.ZERO;
        transfer.nextAttemptAt = now;
        transfer.createdAt = now;
        transfer.updatedAt = now;
        return transfer;
    }

    /**
     * DEBITED -> PAYOUT_REQUESTED: the payout command is on its way. If no
     * answer arrives within {@code timeout} the orchestrator sends it again.
     */
    public void payoutRequested(Duration timeout) {
        move(State.DEBITED, State.PAYOUT_REQUESTED);
        nextAttemptAt = Instant.now().plus(timeout);
    }

    /** Still PAYOUT_REQUESTED after the timeout: the command is sent again. */
    public void payoutRequestResent(Duration timeout) {
        if (state != State.PAYOUT_REQUESTED) {
            throw new IllegalStateException("External transfer " + id + " is " + state + ", not PAYOUT_REQUESTED");
        }
        attempts++;
        nextAttemptAt = Instant.now().plus(timeout);
        updatedAt = Instant.now();
    }

    /** PAYOUT_REQUESTED -> COMPLETED: the bank paid the beneficiary. */
    public boolean paid(String bankReference) {
        if (state != State.PAYOUT_REQUESTED) {
            return false;
        }
        this.bankReference = bankReference;
        move(State.PAYOUT_REQUESTED, State.COMPLETED);
        return true;
    }

    /** PAYOUT_REQUESTED -> COMPENSATING: the bank refused; the debit must be undone. */
    public boolean rejected(String reason) {
        if (state != State.PAYOUT_REQUESTED) {
            return false;
        }
        this.failureReason = truncate(reason);
        move(State.PAYOUT_REQUESTED, State.COMPENSATING);
        return true;
    }

    /**
     * COMPLETED -> COMPENSATING: the bank returned a payout it had made (the
     * beneficiary's account was closed, say); the money must go back.
     */
    public boolean returned(String reason) {
        if (state != State.COMPLETED) {
            return false;
        }
        this.failureReason = truncate(reason);
        move(State.COMPLETED, State.COMPENSATING);
        return true;
    }

    /** COMPENSATING -> FAILED, recording the refund in the same transaction as the refund itself. */
    public void refunded(BigDecimal refund) {
        this.refundedAmount = this.refundedAmount.add(refund);
        move(State.COMPENSATING, State.FAILED);
    }

    /** A step failed (the broker or the database was unavailable): try again later. */
    public void retryLater(String error) {
        attempts++;
        long seconds = Math.min(60, 1L << Math.min(attempts, 6));
        nextAttemptAt = Instant.now().plus(Duration.ofSeconds(seconds));
        // Keep the bank's rejection reason; the step's error is only a fallback.
        if (failureReason == null) {
            failureReason = truncate(error);
        }
        updatedAt = Instant.now();
    }

    public boolean isTerminal() {
        return state == State.COMPLETED || state == State.FAILED;
    }

    private void move(State from, State to) {
        if (state != from) {
            throw new IllegalStateException("External transfer " + id + " is " + state + ", not " + from);
        }
        state = to;
        attempts = 0;
        nextAttemptAt = Instant.now();
        updatedAt = Instant.now();
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 500 ? value : value.substring(0, 500);
    }
}
