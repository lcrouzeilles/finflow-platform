package com.finflow.transaction_service.payout;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExternalTransferRepository extends JpaRepository<ExternalTransfer, UUID> {

    Optional<ExternalTransfer> findByOwnerIdAndIdempotencyKey(UUID ownerId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM ExternalTransfer t WHERE t.id = :id")
    Optional<ExternalTransfer> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Sagas with a step due, locked so that several orchestrator instances
     * split the work instead of running the same step twice.
     */
    @Query(value = """
            SELECT * FROM external_transfers
             WHERE state IN ('DEBITED', 'PAYOUT_REQUESTED', 'COMPENSATING') AND next_attempt_at <= now()
             ORDER BY next_attempt_at
             LIMIT :limit
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ExternalTransfer> claimDue(@Param("limit") int limit);
}
