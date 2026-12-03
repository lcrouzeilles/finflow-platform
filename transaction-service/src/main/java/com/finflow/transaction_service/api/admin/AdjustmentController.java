package com.finflow.transaction_service.api.admin;

import com.finflow.transaction_service.ledger.AdjustmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/** Operator corrections of an account balance (ADMIN role, see SecurityConfig). */
@RestController
@Tag(name = "Admin", description = "Operator endpoints")
public class AdjustmentController {

    private final AdjustmentService adjustmentService;

    public AdjustmentController(AdjustmentService adjustmentService) {
        this.adjustmentService = adjustmentService;
    }

    @PostMapping("/admin/accounts/{accountId}/adjustments")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Correct an account balance with a new journal (negative amounts remove money)")
    public AdjustmentService.Adjustment adjust(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID accountId,
            @Valid @RequestBody AdjustmentRequest request
    ) {
        return adjustmentService.adjust(accountId, request.amount(), request.reason(), operator(jwt));
    }

    private static String operator(Jwt jwt) {
        if (jwt == null) {
            return "unknown";
        }
        String username = jwt.getClaimAsString("preferred_username");
        return username != null ? username : jwt.getSubject();
    }

    public record AdjustmentRequest(
            @NotNull @Digits(integer = 15, fraction = 2) BigDecimal amount,
            @NotBlank @Size(max = 500) String reason
    ) {
    }
}
