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

package de.splatgames.parison.server.identity.account.service.signin;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

/**
 * Lists and ends the browser sessions of the signed-in person: "where am I signed in?".
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A session is named by a handle, the first 16 hexadecimal digits of the SHA-256 of its id; the id itself is
 *       the session cookie's value and never leaves the server.</li>
 *   <li>The browser and operating system of a session are taken from the {@code User-Agent} header when the person
 *       signs in ({@link #remember}); every sign-in path calls it. A session started before has none.</li>
 *   <li>The session that asks cannot be ended here; signing out ends it.</li>
 *   <li>Ending sessions writes {@link SecurityEventKind#OWN_SESSIONS_ENDED}.</li>
 * </ul>
 *
 * <p>The sessions are read through Spring Session's repository, which only the web server has; the component is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Sessions
 */
@Component
public class OwnSessions {

    /**
     * The session attribute that holds the browser and system a session was started from, as {@code browser|system}.
     */
    public static final String DEVICE = "parison.device";

    /**
     * Browsers by the token their user agent carries, most specific first.
     */
    private static final List<Map.Entry<String, String>> BROWSERS = List.of(Map.entry("edg/", "Edge"),
            Map.entry("opr/", "Opera"), Map.entry("firefox/", "Firefox"), Map.entry("chrome/", "Chrome"),
            Map.entry("chromium/", "Chromium"), Map.entry("safari/", "Safari"));

    /**
     * Operating systems by the token their user agent carries, most specific first.
     */
    private static final List<Map.Entry<String, String>> SYSTEMS = List.of(Map.entry("iphone", "iOS"),
            Map.entry("ipad", "iPadOS"), Map.entry("android", "Android"), Map.entry("windows", "Windows"),
            Map.entry("mac os x", "macOS"), Map.entry("cros", "ChromeOS"), Map.entry("linux", "Linux"));

    /**
     * Reads and deletes sessions; present in the web server only.
     */
    @NotNull
    private final ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> repository;

    /**
     * Ends all other sessions in one statement.
     */
    @NotNull
    private final Sessions sessions;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the component.
     *
     * @param repository reads and deletes sessions
     * @param sessions   ends all other sessions
     * @param events     writes the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnSessions(@NotNull final ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> repository,
                       @NotNull final Sessions sessions,
                       @NotNull final SecurityEvents events) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Notes in the request's session which browser and system it was started from.
     *
     * @param request the request that signed in
     */
    public static void remember(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        if (session != null) {
            session.setAttribute(DEVICE, device(request.getHeader("User-Agent")));
        }
    }

    /**
     * Names the browser and system of a user agent.
     *
     * @param userAgent the {@code User-Agent} header, or {@code null}
     * @return {@code browser|system}, each part empty when it is not recognized
     */
    @NotNull
    static String device(@Nullable final String userAgent) {
        final String agent = userAgent == null ? "" : userAgent.toLowerCase(Locale.ROOT);
        return find(BROWSERS, agent) + "|" + find(SYSTEMS, agent);
    }

    /**
     * Returns the sessions of the signed-in person.
     *
     * @param user    the person
     * @param current the id of the session that asks, or {@code null} for a request with an API token
     * @return the sessions, the asking one first, then the most recently used first
     */
    @NotNull
    @Unmodifiable
    public List<AccountViews.OwnSession> list(@NotNull final UserEntity user, @Nullable final String current) {
        return this.all(user).entrySet().stream()
                .map(entry -> view(entry.getKey(), entry.getValue(), entry.getKey().equals(current)))
                .sorted(Comparator.comparing(AccountViews.OwnSession::current).reversed()
                        .thenComparing(AccountViews.OwnSession::lastUsedAt, Comparator.reverseOrder())
                        // Sessions used in the same instant keep a fixed order: the newer one first.
                        .thenComparing(AccountViews.OwnSession::startedAt, Comparator.reverseOrder())
                        .thenComparing(AccountViews.OwnSession::id))
                .toList();
    }

    /**
     * Ends one other session of the signed-in person.
     *
     * @param user    the person
     * @param handle  the session's handle
     * @param current the id of the session that asks, or {@code null}
     * @throws ApiException with status 404 if the person has no session with the handle, 409 if it is the asking
     *                      session
     */
    public void end(@NotNull final UserEntity user, @NotNull final String handle, @Nullable final String current) {
        final String id = this.all(user).keySet().stream().filter(candidate -> handle(candidate).equals(handle))
                .findFirst().orElseThrow(() -> ApiException.notFound("You have no session " + handle
                        + "; it may have ended already"));
        if (id.equals(current)) {
            throw ApiException.conflict("This is the session you are using; sign out to end it");
        }
        this.repository.getObject().deleteById(id);
        this.events.event(SecurityEventKind.OWN_SESSIONS_ENDED).self(user).detail("endedSessions", 1).record();
    }

    /**
     * Ends every session of the signed-in person except the asking one.
     *
     * @param user    the person
     * @param current the id of the session that asks, or {@code null} to end every session
     * @return how many sessions ended
     */
    public int endOthers(@NotNull final UserEntity user, @Nullable final String current) {
        final int ended = current == null ? this.sessions.endAll(user.username())
                : this.sessions.endOthers(user.username(), current);
        this.events.event(SecurityEventKind.OWN_SESSIONS_ENDED).self(user).detail("endedSessions", ended).record();
        return ended;
    }

    /**
     * Returns the sessions of a person by id.
     *
     * @param user the person
     * @return the sessions
     */
    @NotNull
    private Map<String, ? extends Session> all(@NotNull final UserEntity user) {
        return this.repository.getObject().findByPrincipalName(Objects.requireNonNull(user, "user").username());
    }

    /**
     * Describes a session.
     *
     * @param id      its id
     * @param session the session
     * @param current whether it is the asking session
     * @return the description
     */
    @NotNull
    private static AccountViews.OwnSession view(@NotNull final String id,
                                                @NotNull final Session session,
                                                final boolean current) {
        final Object device = session.getAttribute(DEVICE);
        final String[] parts = device instanceof final String text ? text.split("\\|", 2) : new String[0];
        return new AccountViews.OwnSession(handle(id), session.getCreationTime(), session.getLastAccessedTime(),
                parts.length > 0 && !parts[0].isEmpty() ? parts[0] : null,
                parts.length > 1 && !parts[1].isEmpty() ? parts[1] : null, current);
    }

    /**
     * Returns the handle of a session id.
     *
     * @param id the session id
     * @return the first 16 hexadecimal digits of its SHA-256
     */
    @NotNull
    static String handle(@NotNull final String id) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(id.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", exception);
        }
    }

    /**
     * Finds the first name whose token a user agent contains.
     *
     * @param names the tokens and names, most specific first
     * @param agent the user agent in lower case
     * @return the name, or an empty text
     */
    @NotNull
    private static String find(@NotNull final List<Map.Entry<String, String>> names, @NotNull final String agent) {
        return names.stream().filter(entry -> agent.contains(entry.getKey())).map(Map.Entry::getValue).findFirst()
                .orElse("");
    }
}
