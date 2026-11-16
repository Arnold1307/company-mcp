package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.Subscription;
import de.papplic.ccr.catalog.SubscriptionService;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.SetSubscriptionRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Tag(name = "Subscriptions")
@RestController
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    @Operation(summary = "List user subscriptions", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/api/v1/subscriptions")
    public List<Map<String, Object>> list(@AuthenticationPrincipal TprPrincipal p) {
        return subscriptionService.findByUser(p.tenantId(), p.userId()).stream()
                .map(this::toMap).toList();
    }

    @Operation(summary = "Opt in or out of an item", responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/api/v1/items/{itemId}/subscription")
    public Map<String, Object> set(@PathVariable UUID itemId,
                                   @Valid @RequestBody SetSubscriptionRequest request,
                                   @AuthenticationPrincipal TprPrincipal p) {
        return toMap(
                subscriptionService.setSubscription(p.tenantId(), p.userId(), itemId, request.getOptedIn())
        );
    }

    @Operation(summary = "Remove a subscription", responses = @ApiResponse(responseCode = "204"))
    @DeleteMapping("/api/v1/items/{itemId}/subscription")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID itemId,
                       @AuthenticationPrincipal TprPrincipal p) {
        subscriptionService.removeSubscription(p.tenantId(), p.userId(), itemId);
    }

    private Map<String, Object> toMap(Subscription s) {
        return Map.of(
                "id", s.getId().toString(),
                "itemId", s.getItemId().toString(),
                "optedIn", s.isOptedIn());
    }
}
