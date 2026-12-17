/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.identity.agent.authorization;

import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Writes the security log entries of agents signing in, without letting anyone flood the log.
 *
 * <p>Refusals ({@link SecurityEventKind#AGENT_TOKEN_REFUSED}, {@link SecurityEventKind#AGENT_REGISTRATION_REFUSED})
 * are triggered by anyone who can reach the server, so each is recorded at most once per kind, address and reason in
 * a window ({@code parison.agents.refusal-log-window}, 10 minutes by default); the next entry counts the refusals in
 * between as {@code suppressed}. The table of recent refusals holds at most {@value #MAX_ENTRIES} keys and forgets the
 * oldest first, so it stays small however many addresses try. An ended sign-in
 * ({@link SecurityEventKind#AGENT_SIGN_IN_ENDED}) is always recorded: it happens once per sign-in and needs a token
 * the server really issued.
 *
 * <p>Entries are written in a transaction of their own, never with the credential. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SignInEvents {

    /**
     * The most keys of recent refusals kept.
     */
    public static final int MAX_ENTRIES = 10_000;

    /**
     * Writes the entries.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Finds the person of an ended sign-in.
     */
    @NotNull
    private final UserRepository users;

    /**
     * How long one entry stands for all refusals of its key.
     */
    @NotNull
    private final Duration window;

    /**
     * The recent refusals by kind, address and reason, oldest use first.
     */
    @NotNull
    private final Map<String, Recent> recent = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Creates the component.
     *
     * @param events writes the entries
     * @param users  finds the person of an ended sign-in
     * @param window how long one entry stands for all refusals of its key
     */
    public SignInEvents(@NotNull final SecurityEvents events,
                        @NotNull final UserRepository users,
                        @NotNull @Value("${parison.agents.refusal-log-window:10m}") final Duration window) {
        this.events = Objects.requireNonNull(events, "events");
        this.users = Objects.requireNonNull(users, "users");
        this.window = Objects.requireNonNull(window, "window");
    }

    /**
     * Records a refusal, unless one of the same kind, address and reason was recorded within the window.
     *
     * <p>The address is the current request's; outside a request the refusal counts as from no address.
     *
     * @param kind   {@link SecurityEventKind#AGENT_TOKEN_REFUSED} or
     *               {@link SecurityEventKind#AGENT_REGISTRATION_REFUSED}
     * @param reason why, in a few words, never a credential
     * @param error  the protocol's error code, or {@code null}
     */
    public void refused(@NotNull final SecurityEventKind kind,
                        @NotNull final String reason,
                        @Nullable final String error) {
        final String address = RequestContextHolder.getRequestAttributes()
                instanceof final ServletRequestAttributes servlet ? servlet.getRequest().getRemoteAddr() : null;
        final String key = kind.name() + "\u0000" + Objects.requireNonNullElse(address, "") + "\u0000" + reason;
        final Instant now = Instant.now();
        final long suppressed;
        synchronized (this.recent) {
            final Recent last = this.recent.get(key);
            if (last != null && now.isBefore(last.recorded().plus(this.window))) {
                this.recent.put(key, new Recent(last.recorded(), last.suppressed() + 1));
                return;
            }
            suppressed = last == null ? 0 : last.suppressed();
            this.recent.put(key, new Recent(now, 0));
            if (this.recent.size() > MAX_ENTRIES) {
                this.recent.remove(this.recent.keySet().iterator().next());
            }
        }
        this.events.event(kind).via(SecurityEventVia.AGENT).detail("reason", reason).detail("error", error)
                .detail("suppressed", suppressed).recordAlone();
    }

    /**
     * Records that a sign-in was ended because a replaced refresh token came back.
     *
     * @param principalName the login name of the sign-in's person
     * @param clientId      the client
     * @param connection    the connection's id, or {@code null}
     */
    public void ended(@NotNull final String principalName,
                      @NotNull final String clientId,
                      @Nullable final String connection) {
        this.events.event(SecurityEventKind.AGENT_SIGN_IN_ENDED)
                .subject(this.users.findByUsername(principalName).orElse(null)).detail("client", clientId)
                .detail("connection", connection).recordAlone();
    }

    /**
     * The last recorded refusal of a key.
     *
     * @param recorded   when it was recorded
     * @param suppressed how many refusals of the key came after it without an entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Recent(@NotNull Instant recorded, long suppressed) {
    }
}
