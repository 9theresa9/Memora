package com.jianzhang.journal.security;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class SecurityCenterTest {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    final JsonMapper json = new JsonMapper();
    MockMvc mvc;
    String alice, bob;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        alice = "security-a-" + UUID.randomUUID(); bob = "security-b-" + UUID.randomUUID();
        String hash = encoder.encode("synthetic-password-only");
        jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)", alice, hash);
        jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)", bob, hash);
    }

    @Test void sessionsExposeOnlyOpaqueOwnerScopedHandlesAndSafeTimes() throws Exception {
        MockHttpSession first = login(alice), second = login(alice), foreign = login(bob);
        JsonNode result = sessions(first);
        assertThat(result.path("processLocal").asBoolean()).isTrue();
        assertThat(result.path("items").size()).isEqualTo(2);
        Set<String> handles = new HashSet<>();
        int current = 0;
        for (JsonNode item : result.path("items")) {
            assertThat(item.propertyNames()).containsExactlyInAnyOrder("handle", "current", "createdAt", "lastSeenAt");
            handles.add(item.path("handle").asString());
            if (item.path("current").asBoolean()) current++;
            assertThat(Instant.parse(item.path("createdAt").asString())).isBeforeOrEqualTo(Instant.now());
        }
        assertThat(handles).hasSize(2).doesNotContain(first.getId(), second.getId(), foreign.getId());
        assertThat(current).isEqualTo(1);
        assertThat(result.toString()).doesNotContain(alice, bob, "synthetic-password", "JSESSIONID", "192.0.2.", "User-Agent");
        assertThat(sessions(foreign).path("items").size()).isEqualTo(1);
    }

    @Test void revokingOthersActuallyInvalidatesSessionsAndPreservesCurrentCsrf() throws Exception {
        MockHttpSession current = login(alice), other = login(alice), foreign = login(bob);
        String otherId = other.getId(), token = token(current);
        mvc.perform(post("/api/security/sessions/revoke-others").session(current)
            .header("X-CSRF-TOKEN", token).header("X-Archive-Account", alice))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revoked", is(1)))
            .andExpect(jsonPath("$.loggedOut", is(false)));
        assertThat(other.isInvalid()).isTrue();
        assertThat(current.isInvalid()).isFalse(); assertThat(foreign.isInvalid()).isFalse();
        mvc.perform(get("/api/session").cookie(new jakarta.servlet.http.Cookie("JSESSIONID", otherId)))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/security/sessions/revoke-others").session(current)
            .header("X-CSRF-TOKEN", token).header("X-Archive-Account", alice))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revoked", is(0)));
        assertThat(sessions(current).path("items").size()).isEqualTo(1);
    }

    @Test void chosenSessionCanBeRevokedAndCurrentRevocationReturnsLogout() throws Exception {
        MockHttpSession current = login(alice), other = login(alice);
        String otherHandle = currentHandle(sessions(other));
        revoke(current, alice, otherHandle).andExpect(status().isOk())
            .andExpect(jsonPath("$.loggedOut", is(false)));
        assertThat(other.isInvalid()).isTrue(); assertThat(current.isInvalid()).isFalse();
        String currentHandle = currentHandle(sessions(current));
        revoke(current, alice, currentHandle).andExpect(status().isOk())
            .andExpect(jsonPath("$.loggedOut", is(true)));
        assertThat(current.isInvalid()).isTrue();
        mvc.perform(get("/api/session")).andExpect(status().isUnauthorized());
    }

    @Test void foreignUnknownAndGuardedRevocationsDoNotChangeAnySession() throws Exception {
        MockHttpSession current = login(alice), foreign = login(bob);
        String foreignHandle = currentHandle(sessions(foreign));
        revoke(current, alice, foreignHandle).andExpect(status().isNotFound());
        revoke(current, alice, "unknown-handle").andExpect(status().isNotFound());
        mvc.perform(post("/api/security/sessions/revoke-others").session(current).with(csrf()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("EXPECTED_ACCOUNT_REQUIRED")));
        revoke(current, bob, foreignHandle).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code", is("SESSION_CHANGED")));
        mvc.perform(post("/api/security/sessions/revoke-others").session(current).header("X-Archive-Account", alice))
            .andExpect(status().isForbidden());
        assertThat(foreign.isInvalid()).isFalse(); assertThat(current.isInvalid()).isFalse();
        for (String path : List.of("/api/security/sessions", "/api/security/events"))
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @Test void loggedOutAndExpiredSessionsDisappearWithoutExposingStaleHandles() throws Exception {
        MockHttpSession current = login(alice), other = login(alice);
        String stale = currentHandle(sessions(other));
        mvc.perform(post("/logout").session(other).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(sessions(current).path("items").size()).isEqualTo(1);
        revoke(current, alice, stale).andExpect(status().isNotFound());
        MockHttpSession expired = login(alice);
        expired.setMaxInactiveInterval(1);
        Thread.sleep(1100);
        assertThat(sessions(current).path("items").size()).isEqualTo(1);
        assertThat(expired.isInvalid()).isTrue();
    }

    @Test void loginOutcomesAreFixedRedactedEventsAndUnknownAccountsHaveNoHistory() throws Exception {
        Instant before = Instant.now().minusSeconds(1);
        mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", alice).param("password", "private-wrong-password")
            .header("User-Agent", "private-agent").with(r -> { r.setRemoteAddr("192.0.2.177"); return r; }))
            .andExpect(status().isUnauthorized());
        MockHttpSession current = login(alice);
        JsonNode events = node(mvc.perform(get("/api/security/events").session(current)).andExpect(status().isOk()).andReturn());
        assertThat(events.path("items").size()).isEqualTo(2);
        Set<String> outcomes = new HashSet<>();
        for (JsonNode event : events.path("items")) {
            assertThat(event.propertyNames()).containsExactlyInAnyOrder("type", "result", "occurredAt");
            assertThat(event.path("type").asString()).isEqualTo("LOGIN");
            outcomes.add(event.path("result").asString());
            assertThat(Instant.parse(event.path("occurredAt").asString())).isBetween(before, Instant.now());
        }
        assertThat(outcomes).containsExactlyInAnyOrder("SUCCESS", "FAILURE");
        assertThat(events.toString()).doesNotContain(alice, "private", "192.0.2.177", "\"" + current.getId() + "\"");
        mvc.perform(get("/api/security/events").with(user(bob))).andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test void eventsPruneNinetyDayAgeAndThousandOwnerCapAndPageAtTwenty() throws Exception {
        Instant now = Instant.now();
        for (int i = 0; i < 1003; i++) {
            Instant at = i < 2 ? now.minus(Duration.ofDays(91)) : now.minusSeconds(i);
            jdbc.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
                UUID.randomUUID().toString(), alice, "LOGIN", "SUCCESS", java.sql.Timestamp.from(at));
        }
        jdbc.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
            UUID.randomUUID().toString(), bob, "LOGIN", "FAILURE", java.sql.Timestamp.from(now));
        mvc.perform(get("/api/security/events").with(user(alice)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(20)))
            .andExpect(jsonPath("$.page", is(0))).andExpect(jsonPath("$.hasNext", is(true)))
            .andExpect(jsonPath("$.retentionDays", is(90))).andExpect(jsonPath("$.maxEvents", is(1000)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=?", Integer.class, alice)).isEqualTo(1000);
        assertThat(jdbc.queryForObject("SELECT MIN(occurred_at) FROM security_events WHERE owner=?", java.sql.Timestamp.class, alice).toInstant())
            .isAfter(now.minus(Duration.ofDays(90)));
        mvc.perform(get("/api/security/events").with(user(alice)).param("page", "49"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(20))).andExpect(jsonPath("$.hasNext", is(false)));
        mvc.perform(get("/api/security/events").with(user(alice)).param("page", "50"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.hasNext", is(false)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=?", Integer.class, bob)).isEqualTo(1);
    }

    @Test void servletInvalidationDoesNotDeadlockWithConcurrentRegistryListing() throws Exception {
        var registry = new SecurityCenterSessions();
        var enteredInvalidation = new java.util.concurrent.CountDownLatch(1);
        var allowCallback = new java.util.concurrent.CountDownLatch(1);
        var enteredMetadata = new java.util.concurrent.CountDownLatch(1);
        MockHttpSession target = new MockHttpSession() {
            @Override public synchronized void invalidate() {
                enteredInvalidation.countDown();
                try { assertThat(allowCallback.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue(); }
                catch (InterruptedException error) { throw new AssertionError(error); }
                super.invalidate();
            }
            @Override public int getMaxInactiveInterval() {
                enteredMetadata.countDown();
                synchronized (this) { return super.getMaxInactiveInterval(); }
            }
        };
        registry.login(alice, target);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable); thread.setDaemon(true); return thread;
        });
        try {
            var invalidation = pool.submit(target::invalidate);
            assertThat(enteredInvalidation.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var listing = pool.submit(() -> registry.list(alice, null));
            assertThat(enteredMetadata.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            allowCallback.countDown();
            invalidation.get(3, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(listing.get(3, java.util.concurrent.TimeUnit.SECONDS).items()).isEmpty();
        } finally { allowCallback.countDown(); pool.shutdownNow(); }
    }

    @Test void concurrentEventWritersEnforceCapWithoutDroppingNewOutcomes() throws Exception {
        Instant old = Instant.now().minus(Duration.ofDays(1));
        for (int i = 0; i < 1000; i++) jdbc.update(
            "INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
            UUID.randomUUID().toString(), alice, "LOGIN", "SUCCESS", java.sql.Timestamp.from(old));
        SecurityEvents events = context.getBean(SecurityEvents.class);
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            List<java.util.concurrent.Future<?>> writes = new ArrayList<>();
            for (int i = 0; i < 8; i++) writes.add(pool.submit(() -> {
                try { start.await(); } catch (InterruptedException error) { throw new AssertionError(error); }
                events.record(alice, SecurityEvents.Type.EXPORT_GENERATED, SecurityEvents.Result.SUCCESS);
            }));
            start.countDown();
            for (var write : writes) write.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=?", Integer.class, alice)).isEqualTo(1000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=? AND event_type='EXPORT_GENERATED'",
            Integer.class, alice)).isEqualTo(8);
    }

    @Test void unknownLoginNamesNeverBecomeOwnersAndThrottleRecordsOnlyFixedCodes() throws Exception {
        String unknown = "absent-" + UUID.randomUUID();
        mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", unknown).param("password", "not-persisted")
            .with(r -> { r.setRemoteAddr("192.0.2.211"); return r; })).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=?", Integer.class, unknown)).isZero();
        var throttle = context.getBean(SecurityConfiguration.LoginThrottle.class);
        for (int i = 0; i < 8; i++) assertThat(throttle.allow("u:" + alice)).isTrue();
        mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", alice).param("password", "not-persisted")
            .with(r -> { r.setRemoteAddr("192.0.2.212"); return r; }))
            .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "900"));
        mvc.perform(get("/api/security/events").with(user(alice))).andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].type", is("LOGIN_THROTTLED")))
            .andExpect(jsonPath("$.items[0].result", is("FAILURE")));
        String rejectedId = UUID.randomUUID().toString();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
            rejectedId, alice, "arbitrary-private-text", "SUCCESS", java.sql.Timestamp.from(Instant.now())))
            .isInstanceOf(org.springframework.dao.DataAccessException.class)
            .hasCauseInstanceOf(java.sql.SQLException.class)
            .satisfies(error -> assertThat(error.getCause().getMessage().toLowerCase(Locale.ROOT)).contains("security_event_type"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE id=?", Integer.class, rejectedId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=? AND event_type=?",
            Integer.class, alice, "arbitrary-private-text")).isZero();
    }

    @Test void reauthenticationChangesHandleAndOwnerOnTheSameActualSession() throws Exception {
        MockHttpSession session = login(alice);
        String oldHandle = currentHandle(sessions(session));
        mvc.perform(post("/login").servletPath("/login").session(session).with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", bob).param("password", "synthetic-password-only"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username", is(bob)));
        assertThat(currentHandle(sessions(session))).isNotEqualTo(oldHandle);
        assertThat(context.getBean(SecurityCenterSessions.class).list(alice, null).items()).isEmpty();
        revoke(session, bob, oldHandle).andExpect(status().isNotFound());
        assertThat(session.isInvalid()).isFalse();
    }

    @Test void registryRejectsAbsentInvalidatedAndOwnerMismatchedSessionContexts() {
        var registry = new SecurityCenterSessions();
        MockHttpSession session = new MockHttpSession();
        registry.login(alice, session);
        assertThat(registry.observe(alice, null)).isFalse();
        assertThat(registry.observe(bob, session)).isFalse();
        assertThat(registry.observe(alice, session)).isTrue();
        session.invalidate();
        assertThat(registry.observe(alice, session)).isFalse();
        assertThat(registry.list(alice, null).items()).isEmpty();
    }

    @Test void paddedFailedUsernameUsesTheSameTrimmedCaseSensitiveOwnerAsAuthentication() throws Exception {
        String mixed = "CaseOwner-" + UUID.randomUUID();
        jdbc.update("INSERT INTO users(username,password_hash) VALUES(?,?)", mixed, encoder.encode("synthetic-password-only"));
        mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", " \t" + mixed + "\r\n ").param("password", "wrong")
            .with(r -> { r.setRemoteAddr("192.0.2.221"); return r; })).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=? AND event_type='LOGIN' AND result='FAILURE'",
            Integer.class, mixed)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=?", Integer.class, mixed.toLowerCase(Locale.ROOT))).isZero();
    }

    @Test void paddedUsernameCannotBypassNormalizedThrottleBucketAndRecordsForRealOwner() throws Exception {
        var throttle = context.getBean(SecurityConfiguration.LoginThrottle.class);
        for (int i = 0; i < 8; i++) assertThat(throttle.allow("u:" + alice)).isTrue();
        mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", "  " + alice + "  ").param("password", "wrong")
            .with(r -> { r.setRemoteAddr("192.0.2.222"); return r; })).andExpect(status().isTooManyRequests());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=? AND event_type='LOGIN_THROTTLED'",
            Integer.class, alice)).isEqualTo(1);
    }

    @Test void throttledBurstRecordsOncePerAccountWindowAndPreservesPriorHistory() throws Exception {
        Instant old = Instant.now().minus(Duration.ofDays(1));
        for (int i = 0; i < 999; i++) jdbc.update(
            "INSERT INTO security_events(id,owner,event_type,result,occurred_at) VALUES(?,?,?,?,?)",
            UUID.randomUUID().toString(), alice, "LOGOUT", "SUCCESS", java.sql.Timestamp.from(old));
        var throttle = context.getBean(SecurityConfiguration.LoginThrottle.class);
        for (int i = 0; i < 8; i++) assertThat(throttle.allow("u:" + alice)).isTrue();
        for (int i = 0; i < 12; i++) {
            String ip = "192.0.2." + (230 + i);
            mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
                .param("username", alice).param("password", "wrong")
                .with(r -> { r.setRemoteAddr(ip); return r; }))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "900"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=? AND event_type='LOGIN_THROTTLED'",
            Integer.class, alice)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM security_events WHERE owner=? AND event_type='LOGOUT'",
            Integer.class, alice)).isEqualTo(999);
    }

    MockHttpSession login(String owner) throws Exception {
        MvcResult result = mvc.perform(post("/login").servletPath("/login").with(csrf()).accept(MediaType.APPLICATION_JSON)
            .param("username", owner).param("password", "synthetic-password-only"))
            .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
    JsonNode sessions(MockHttpSession session) throws Exception {
        return node(mvc.perform(get("/api/security/sessions").session(session)).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store")).andReturn());
    }
    String currentHandle(JsonNode sessions) {
        for (JsonNode item : sessions.path("items")) if (item.path("current").asBoolean()) return item.path("handle").asString();
        throw new AssertionError("No current session");
    }
    String token(MockHttpSession session) throws Exception {
        return node(mvc.perform(get("/api/csrf").session(session)).andReturn()).path("token").asString();
    }
    ResultActions revoke(MockHttpSession session, String owner, String handle) throws Exception {
        return mvc.perform(post("/api/security/sessions/" + handle + "/revoke").session(session).with(csrf())
            .header("X-Archive-Account", owner));
    }
    JsonNode node(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()); }
}
