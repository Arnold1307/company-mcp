package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.NotificationPageDto;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notifications;
    private final NotificationHub hub;

    @GetMapping
    public NotificationPageDto list(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size
    ) {
        return notifications.list(principal, unreadOnly, Math.max(0, page), Math.min(Math.max(1, size), 100));
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal TprPrincipal principal) {
        return Map.of("unreadCount", notifications.unreadCount(principal));
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@AuthenticationPrincipal TprPrincipal principal) {
        return hub.subscribe(principal.userId());
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        notifications.markRead(principal, id);
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead(@AuthenticationPrincipal TprPrincipal principal) {
        notifications.markAllRead(principal);
    }
}
