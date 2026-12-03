package com.finflow.transaction_service.domain.transaction;

import jakarta.persistence.*;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Table(name = "transactions")
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, length = 100, unique = true)
    private String idempotencyKey;

    /** Null for deposits: the money comes from the payment provider. */
    @Column(name = "source_account_id")
    private UUID sourceAccountId;

    /** Null for withdrawals: the money leaves the system. */
    @Column(name = "destination_account_id")
    private UUID destinationAccountId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionType type;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Transaction() {
    }

    public Transaction(
            UUID sourceAccountId,
            UUID destinationAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
        if (sourceAccountId == null) {
            throw new IllegalArgumentException(
                    "Source account ID cannot be null"
            );
        }

        if (destinationAccountId == null) {
            throw new IllegalArgumentException(
                    "Destination account ID cannot be null"
            );
        }

        if (sourceAccountId.equals(destinationAccountId)) {
            throw new IllegalArgumentException(
                    "Source and destination accounts must be different"
            );
        }

        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Transaction amount must be greater than zero"
            );
        }

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException(
                    "Transaction currency cannot be blank"
            );
        }

        if (currency.length() != 3) {
            throw new IllegalArgumentException(
                    "Transaction currency must contain 3 characters"
            );
        }

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Idempotency key cannot be blank"
            );
        }

        if (idempotencyKey.length() > 100) {
            throw new IllegalArgumentException(
                    "Idempotency key cannot exceed 100 characters"
            );
        }

        this.type = TransactionType.TRANSFER;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.amount = amount;
        this.currency = currency;
        this.idempotencyKey = idempotencyKey;
        this.status = TransactionStatus.PENDING;
        this.createdAt = Instant.now();
    }

    private Transaction(
            TransactionType type,
            UUID destinationAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
        if (destinationAccountId == null) {
            throw new IllegalArgumentException(
                    "Destination account ID cannot be null"
            );
        }

        validateAmountCurrencyAndKey(amount, currency, idempotencyKey);

        this.type = type;
        this.sourceAccountId = null;
        this.destinationAccountId = destinationAccountId;
        this.amount = amount;
        this.currency = currency;
        this.idempotencyKey = idempotencyKey;
        this.status = TransactionStatus.PENDING;
        this.createdAt = Instant.now();
    }

    /**
     * Ledger entry for money entering the system from the payment provider:
     * no source account, the destination is credited.
     */
    public static Transaction deposit(
            UUID destinationAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
        return new Transaction(
                TransactionType.DEPOSIT,
                destinationAccountId,
                amount,
                currency,
                idempotencyKey
        );
    }

    /**
     * Ledger entry for money leaving the system: the source is debited and
     * there is no destination account.
     */
    public static Transaction withdrawal(
            UUID sourceAccountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
        if (sourceAccountId == null) {
            throw new IllegalArgumentException(
                    "Source account ID cannot be null"
            );
        }

        validateAmountCurrencyAndKey(amount, currency, idempotencyKey);

        Transaction transaction = new Transaction();
        transaction.type = TransactionType.WITHDRAWAL;
        transaction.sourceAccountId = sourceAccountId;
        transaction.amount = amount;
        transaction.currency = currency;
        transaction.idempotencyKey = idempotencyKey;
        transaction.status = TransactionStatus.PENDING;
        transaction.createdAt = Instant.now();
        return transaction;
    }

    private static void validateAmountCurrencyAndKey(
            BigDecimal amount,
            String currency,
            String idempotencyKey
    ) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Transaction amount must be greater than zero"
            );
        }

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException(
                    "Transaction currency cannot be blank"
            );
        }

        if (currency.length() != 3) {
            throw new IllegalArgumentException(
                    "Transaction currency must contain 3 characters"
            );
        }

        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Idempotency key cannot be blank"
            );
        }

        if (idempotencyKey.length() > 100) {
            throw new IllegalArgumentException(
                    "Idempotency key cannot exceed 100 characters"
            );
        }
    }

    public void markAsCompleted() {
        if (this.status != TransactionStatus.PENDING) {
            throw new IllegalStateException(
                    "Only pending transactions can be completed"
            );
        }

        this.status = TransactionStatus.COMPLETED;
    }
}
