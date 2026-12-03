package com.finflow.transaction_service.api.account;

import com.finflow.transaction_service.idempotency.IdempotencyGuard;
import com.finflow.transaction_service.idempotency.IdempotentRequest;
import com.finflow.transaction_service.service.OwnerIdentityService;
import com.finflow.transaction_service.service.withdrawal.WithdrawalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@Tag(name = "Accounts", description = "Account management operations")
public class WithdrawalController {

    private final WithdrawalService withdrawalService;
    private final OwnerIdentityService ownerIdentityService;
    private final IdempotencyGuard idempotency;

    public WithdrawalController(
            WithdrawalService withdrawalService,
            OwnerIdentityService ownerIdentityService,
            IdempotencyGuard idempotency
    ) {
        this.withdrawalService = withdrawalService;
        this.ownerIdentityService = ownerIdentityService;
        this.idempotency = idempotency;
    }

    @PostMapping("/accounts/{accountId}/withdrawals")
    @Operation(summary = "Withdraw money from one of the authenticated user's accounts",
            description = "Idempotent by the Idempotency-Key header: a retry with the same key and amount returns "
                    + "the original response (Idempotent-Replayed: true); while the original is still running it "
                    + "answers 409, and with another amount 422.")
    public ResponseEntity<?> withdraw(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID accountId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request
    ) {
        UUID ownerId = ownerIdentityService.resolveOwnerId(jwt);
        String fingerprint = IdempotentRequest.fingerprint("POST /accounts/" + accountId + "/withdrawals amount="
                + request.amount().stripTrailingZeros().toPlainString());
        return idempotency.execute(new IdempotentRequest(ownerId, idempotencyKey, fingerprint), key ->
                ResponseEntity.status(HttpStatus.CREATED)
                        .body(withdrawalService.withdraw(accountId, ownerId, request.amount(), key)));
    }

    public record WithdrawalRequest(
            @NotNull @DecimalMin(value = "0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount
    ) {
    }
}
