package com.finflow.transaction_service.api.account;

import com.finflow.transaction_service.service.OwnerIdentityService;
import com.finflow.transaction_service.service.withdrawal.Withdrawal;
import com.finflow.transaction_service.service.withdrawal.WithdrawalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@Tag(name = "Accounts", description = "Account management operations")
public class WithdrawalController {

    private final WithdrawalService withdrawalService;
    private final OwnerIdentityService ownerIdentityService;

    public WithdrawalController(WithdrawalService withdrawalService, OwnerIdentityService ownerIdentityService) {
        this.withdrawalService = withdrawalService;
        this.ownerIdentityService = ownerIdentityService;
    }

    @PostMapping("/accounts/{accountId}/withdrawals")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Withdraw money from one of the authenticated user's accounts")
    public Withdrawal withdraw(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID accountId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request
    ) {
        UUID ownerId = ownerIdentityService.resolveOwnerId(jwt);
        return withdrawalService.withdraw(accountId, ownerId, request.amount(), idempotencyKey);
    }

    public record WithdrawalRequest(
            @NotNull @DecimalMin(value = "0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount
    ) {
    }
}
