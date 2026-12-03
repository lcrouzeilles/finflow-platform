package com.finflow.transaction_service.api.account;

import com.finflow.transaction_service.ledger.movements.MovementPage;
import com.finflow.transaction_service.ledger.movements.MovementService;
import com.finflow.transaction_service.service.OwnerIdentityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Accounts", description = "Account management operations")
public class MovementController {

    private final MovementService movementService;
    private final OwnerIdentityService ownerIdentityService;

    public MovementController(MovementService movementService, OwnerIdentityService ownerIdentityService) {
        this.movementService = movementService;
        this.ownerIdentityService = ownerIdentityService;
    }

    @GetMapping("/accounts/{accountId}/movements")
    @Operation(summary = "An account's movements, newest first",
            description = "Pages of up to 200 (default 20). Pass the previous page's nextCursor as cursor for the "
                    + "next one; nextCursor is null on the last page.")
    public MovementPage movements(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID accountId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor
    ) {
        return movementService.page(accountId, ownerIdentityService.resolveOwnerId(jwt), limit, cursor);
    }
}
