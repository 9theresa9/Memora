package com.jianzhang.journal.security;

import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/security")
public class SecurityCenterController {
    private final SecurityCenterSessions sessions;
    private final SecurityEvents events;
    public SecurityCenterController(SecurityCenterSessions sessions, SecurityEvents events) {
        this.sessions = sessions; this.events = events;
    }
    @GetMapping("/sessions")
    SecurityCenterSessions.Sessions sessions(Principal principal, HttpServletRequest request) {
        return sessions.list(principal.getName(), request.getSession(false));
    }
    @PostMapping("/sessions/{handle}/revoke")
    SecurityCenterSessions.Revocation revoke(@PathVariable String handle, Principal principal, HttpServletRequest request) {
        String owner = principal.getName();
        SecurityCenterSessions.Revocation result = sessions.revoke(owner, handle, request.getSession(false));
        if (result.loggedOut()) SecurityContextHolder.clearContext();
        events.record(owner, SecurityEvents.Type.SESSION_REVOKED, SecurityEvents.Result.SUCCESS);
        return result;
    }
    @PostMapping("/sessions/revoke-others")
    SecurityCenterSessions.Revocation revokeOthers(Principal principal, HttpServletRequest request) {
        String owner = principal.getName();
        SecurityCenterSessions.Revocation result = sessions.revokeOthers(owner, request.getSession(false));
        events.record(owner, SecurityEvents.Type.OTHER_SESSIONS_REVOKED, SecurityEvents.Result.SUCCESS);
        return result;
    }
    @GetMapping("/events")
    SecurityEvents.Page events(Principal principal, @RequestParam(defaultValue="0") int page) {
        return events.page(principal.getName(), page);
    }
}
