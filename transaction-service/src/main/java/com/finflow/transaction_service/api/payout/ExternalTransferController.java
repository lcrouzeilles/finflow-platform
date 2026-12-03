package com.finflow.transaction_service.api.payout;

import com.finflow.transaction_service.idempotency.IdempotencyGuard;
import com.finflow.transaction_service.idempotency.IdempotentRequest;
import com.finflow.transaction_service.payout.ExternalTransfer;
import com.finflow.transaction_service.payout.ExternalTransferService;
import com.finflow.transaction_service.service.OwnerIdentityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/external-transfers")
@Tag(name = "External transfers", description = "Transfers to other banks (orchestrated saga)")
public class ExternalTransferController {

    private final ExternalTransferService service;
    private final OwnerIdentityService ownerIdentityService;
    private final IdempotencyGuard idempotency;

    public ExternalTransferController(
            ExternalTransferService service,
            OwnerIdentityService ownerIdentityService,
            IdempotencyGuard idempotency
    ) {
        this.service = service;
        this.ownerIdentityService = ownerIdentityService;
        this.idempotency = idempotency;
    }

    @PostMapping
    @Operation(summary = "Send money to an account at another bank",
            description = "Debits the account at once and answers 202 Accepted; the payout runs asynchronously. "
                    + "Poll GET /external-transfers/{id}: COMPLETED when the bank paid, FAILED (money refunded) "
                    + "when it refused.")
    public ResponseEntity<?> start(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ExternalTransferRequest request
    ) {
        UUID ownerId = ownerIdentityService.resolveOwnerId(jwt);
        String fingerprint = IdempotentRequest.fingerprint("POST /external-transfers " + request.sourceAccountId()
                + " " + request.amount().stripTrailingZeros().toPlainString() + " " + request.beneficiaryBank()
                + " " + request.beneficiaryAccount());
        return idempotency.execute(new IdempotentRequest(ownerId, idempotencyKey, fingerprint), key ->
                ResponseEntity.status(HttpStatus.ACCEPTED).body(ExternalTransferResponse.from(service.start(
                        ownerId, request.sourceAccountId(), request.amount(), request.beneficiaryBank(),
                        request.beneficiaryAccount(), key))));
    }

    @GetMapping("/{id}")
    @Operation(summary = "State of one of the authenticated user's external transfers")
    public ExternalTransferResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ExternalTransferResponse.from(service.get(id, ownerIdentityService.resolveOwnerId(jwt)));
    }

    public record ExternalTransferRequest(
            @NotNull UUID sourceAccountId,
            @NotNull @DecimalMin("0.01") @Digits(integer = 15, fraction = 2) BigDecimal amount,
            @NotBlank @Size(max = 100) String beneficiaryBank,
            @NotBlank @Size(max = 100) String beneficiaryAccount
    ) {
    }

    public record ExternalTransferResponse(
            UUID id,
            UUID sourceAccountId,
            BigDecimal amount,
            String currency,
            String beneficiaryBank,
            String beneficiaryAccount,
            ExternalTransfer.State state,
            String failureReason,
            String bankReference,
            BigDecimal refundedAmount,
            Instant createdAt,
            Instant updatedAt
    ) {
        static ExternalTransferResponse from(ExternalTransfer t) {
            return new ExternalTransferResponse(t.getId(), t.getSourceAccountId(), t.getAmount(), t.getCurrency(),
                    t.getBeneficiaryBank(), t.getBeneficiaryAccount(), t.getState(), t.getFailureReason(),
                    t.getBankReference(), t.getRefundedAmount(), t.getCreatedAt(), t.getUpdatedAt());
        }
    }
}
