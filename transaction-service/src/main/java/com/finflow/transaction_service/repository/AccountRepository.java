package com.finflow.transaction_service.repository;

import com.finflow.transaction_service.domain.account.Account;
import com.finflow.transaction_service.domain.account.AccountNumber;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {
    Optional<Account> findByAccountNumber(AccountNumber accountNumber);

    boolean existsByAccountNumber(AccountNumber accountNumber);

    /**
     * Debits only if the balance covers the amount, in one atomic statement:
     * the check and the write cannot be separated by another transaction.
     * Returns the number of rows updated (0 = insufficient funds or no such
     * account).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE accounts
               SET balance = balance - :amount, version = version + 1
             WHERE id = :id AND balance >= :amount
            """, nativeQuery = true)
    int debitIfCovered(@Param("id") UUID id, @Param("amount") BigDecimal amount);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);
}
