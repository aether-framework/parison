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

package de.splatgames.parison.server.identity.secondfactor.service;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Keeps what an anonymous browser's sign-in needs between two requests without creating a stored session: the
 * options of a passkey sign-in, a provider's authorization request.
 *
 * <p>Anybody can ask for passkey options or press a provider's button, so storing a database session for each
 * request would let a loop fill the database. A browser that has a session already keeps the value in it; a browser
 * without one gets an HttpOnly cookie with a random id, and the value is kept in memory under that id for
 * {@link #LIFETIME}. At most {@value #MAX_ENTRIES} values are kept; beyond that the oldest go first, so a flood can
 * at worst make a person press the button again. Values are taken once. The component is thread-safe; each server
 * process keeps its own values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SessionlessStore {

    /**
     * The cookie that names a browser's values.
     */
    public static final String COOKIE = "PARISON_SIGN_IN";

    /**
     * How long a value is kept.
     */
    public static final Duration LIFETIME = Duration.ofMinutes(10);

    /**
     * The most values kept.
     */
    public static final int MAX_ENTRIES = 10_000;

    /**
     * What a cookie's id looks like.
     */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{43}");

    /**
     * Makes the ids.
     */
    @NotNull
    private final SecureRandom random = new SecureRandom();

    /**
     * The values by browser id and name, oldest first.
     */
    @NotNull
    private final Map<String, Kept> values = new LinkedHashMap<>();

    /**
     * The source of time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the store.
     *
     * @param clock the source of time
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    public SessionlessStore(@NotNull final Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Keeps a value: in the browser's session when it has one, otherwise in memory under the browser's cookie.
     *
     * @param request  the request
     * @param response the response, which may receive the cookie
     * @param name     the value's name
     * @param value    the value
     */
    public void keep(@NotNull final HttpServletRequest request,
                     @NotNull final HttpServletResponse response,
                     @NotNull final String name,
                     @NotNull final Serializable value) {
        final HttpSession session = request.getSession(false);
        if (session != null) {
            session.setAttribute(name, value);
            return;
        }
        String id = cookie(request);
        if (id == null) {
            final byte[] bytes = new byte[32];
            this.random.nextBytes(bytes);
            id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE, id).path("/").httpOnly(true)
                    .secure(request.isSecure()).sameSite("Lax").maxAge(LIFETIME).build().toString());
        }
        synchronized (this.values) {
            final Instant now = this.clock.instant();
            final String key = id + "\u0000" + name;
            this.values.remove(key);
            this.values.put(key, new Kept(value, now.plus(LIFETIME)));
            final Iterator<Map.Entry<String, Kept>> oldest = this.values.entrySet().iterator();
            while (oldest.hasNext()) {
                final Map.Entry<String, Kept> entry = oldest.next();
                if (this.values.size() > MAX_ENTRIES || !entry.getValue().until().isAfter(now)) {
                    oldest.remove();
                } else {
                    break;
                }
            }
        }
    }

    /**
     * Takes a value once: from the browser's session, or from memory under the browser's cookie.
     *
     * @param request the request
     * @param name    the value's name
     * @param type    the value's type
     * @param <T>     the value's type
     * @return the value, or empty if there is none of that type or it is too old
     */
    @NotNull
    public <T> Optional<T> take(@NotNull final HttpServletRequest request,
                                @NotNull final String name,
                                @NotNull final Class<T> type) {
        final HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(name) != null) {
            final Object value = session.getAttribute(name);
            session.removeAttribute(name);
            return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
        }
        final String id = cookie(request);
        if (id == null) {
            return Optional.empty();
        }
        final Kept kept;
        synchronized (this.values) {
            kept = this.values.remove(id + "\u0000" + name);
        }
        if (kept == null || !kept.until().isAfter(this.clock.instant()) || !type.isInstance(kept.value())) {
            return Optional.empty();
        }
        return Optional.of(type.cast(kept.value()));
    }

    /**
     * Tells how many values are kept in memory, for tests.
     *
     * @return the number
     */
    public int size() {
        synchronized (this.values) {
            return this.values.size();
        }
    }

    /**
     * Returns the id in the browser's cookie.
     *
     * @param request the request
     * @return the id, or {@code null} if there is none or it is malformed
     */
    @Nullable
    private static String cookie(@NotNull final HttpServletRequest request) {
        final Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (final Cookie cookie : cookies) {
            if (COOKIE.equals(cookie.getName()) && ID.matcher(cookie.getValue()).matches()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * A kept value.
     *
     * @param value the value
     * @param until until when it is kept
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Kept(@NotNull Serializable value, @NotNull Instant until) {
    }
}
