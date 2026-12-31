package com.jianzhang.journal.security;

import com.jianzhang.journal.shared.ArchiveProblem;

import jakarta.servlet.http.*;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/** Live servlet sessions, never a database list that can outlive or fail to revoke the real session. */
@Component
public class SecurityCenterSessions {
    private static final String ATTRIBUTE = SecurityCenterSessions.class.getName() + ".binding";
    private final Map<String, Binding> active = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock = Clock.systemUTC();
    public record Session(String handle, boolean current, Instant createdAt, Instant lastSeenAt) {}
    public record Sessions(List<Session> items, boolean processLocal) {}
    public record Revocation(int revoked, boolean loggedOut) {}

    public void login(String owner, HttpSession session) {
        Object old = session.getAttribute(ATTRIBUTE);
        if (old instanceof Binding binding) {
            binding.revoked.set(true); active.remove(binding.handle, binding);
        }
        byte[] bytes = new byte[24]; random.nextBytes(bytes);
        String handle = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Binding binding = new Binding(handle, owner, session, clock.instant());
        active.put(handle, binding);
        try { session.setAttribute(ATTRIBUTE, binding); }
        catch (IllegalStateException expired) { binding.revoked.set(true); active.remove(handle, binding); throw expired; }
    }

    /** Returns false if an already loaded security context belonged to an expired/invalidated session. */
    public boolean observe(String owner, HttpSession session) {
        if (session == null) return false;
        try {
            Object value = session.getAttribute(ATTRIBUTE);
            if (value instanceof Binding binding) {
                if (!binding.owner.equals(owner) || !live(binding)) return false;
                binding.lastSeen = clock.instant();
            } else login(owner, session);
            return true;
        } catch (IllegalStateException expired) { return false; }
    }

    public Sessions list(String owner, HttpSession current) {
        removeExpired();
        List<Session> items = active.values().stream().filter(b -> b.owner.equals(owner))
            .filter(b -> !b.revoked.get())
            .sorted(Comparator.comparing((Binding b) -> b.created).reversed().thenComparing(b -> b.handle))
            .map(b -> new Session(b.handle, b.session == current, b.created, b.lastSeen)).toList();
        return new Sessions(items, true);
    }

    public Revocation revoke(String owner, String handle, HttpSession current) {
        removeExpired();
        Binding target = active.get(handle);
        if (target == null || !target.owner.equals(owner) || !live(target)) throw ArchiveProblem.missing();
        boolean loggedOut = target.session == current;
        if (!invalidate(target)) throw ArchiveProblem.missing();
        return new Revocation(1, loggedOut);
    }

    public Revocation revokeOthers(String owner, HttpSession current) {
        removeExpired();
        List<Binding> targets = active.values().stream().filter(b -> b.owner.equals(owner) && b.session != current).toList();
        int count = 0;
        for (Binding target : targets) if (invalidate(target)) count++;
        return new Revocation(count, false);
    }

    private void removeExpired() {
        for (Binding binding : List.copyOf(active.values())) live(binding);
    }

    private boolean live(Binding binding) {
        if (binding.revoked.get() || active.get(binding.handle) != binding) return false;
        try {
            int seconds = binding.session.getMaxInactiveInterval();
            Instant lastAccess = Instant.ofEpochMilli(binding.session.getLastAccessedTime());
            if (seconds > 0 && !lastAccess.plusSeconds(seconds).isAfter(clock.instant())) {
                invalidate(binding); return false;
            }
            return !binding.revoked.get();
        } catch (IllegalStateException expired) { binding.revoked.set(true); active.remove(binding.handle, binding); return false; }
    }

    private boolean invalidate(Binding binding) {
        if (!binding.revoked.compareAndSet(false, true)) return false;
        active.remove(binding.handle, binding);
        try { binding.session.invalidate(); } catch (IllegalStateException alreadyExpired) { /* Already inaccessible. */ }
        return true;
    }

    private final class Binding implements HttpSessionBindingListener {
        final String handle, owner;
        final HttpSession session;
        final Instant created;
        volatile Instant lastSeen;
        final AtomicBoolean revoked = new AtomicBoolean();
        Binding(String handle, String owner, HttpSession session, Instant created) {
            this.handle = handle; this.owner = owner; this.session = session; this.created = created; this.lastSeen = created;
        }
        @Override public void valueUnbound(HttpSessionBindingEvent event) {
            revoked.set(true); active.remove(handle, this);
        }
    }
}
