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

package de.splatgames.parison.server.identity.provider.service.signin;

import de.splatgames.parison.server.common.web.ApiException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The page of the shell a sign-in through a provider returns to after connecting or confirming, checked so it can
 * only ever be a page of this server.
 *
 * <p>A return path is a path with an optional query, such as {@code /server/people?filter=invited}, and nothing else.
 * It is refused when it could lead anywhere but this server or into its API:
 * <ul>
 *   <li>it does not start with exactly one {@code /} ({@code //host} and {@code /\host} name another host to a
 *       browser);</li>
 *   <li>it holds a character outside printable ASCII, a space, a backslash or a fragment;</li>
 *   <li>it holds a percent-encoded slash, backslash, percent sign or control character, which a later decoding could
 *       turn into one of the above;</li>
 *   <li>it parses with a scheme or a host;</li>
 *   <li>it leads into {@code /api}, where a navigation would start another flow instead of showing a page.</li>
 * </ul>
 * The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReturnPath {

    /**
     * The longest return path accepted.
     */
    public static final int MAX_LENGTH = 512;

    /**
     * The characters a return path may hold: printable ASCII without space, backslash and {@code #}.
     */
    @NotNull
    private static final Pattern ALLOWED = Pattern.compile("[!-\\[\\]-~&&[^#]]+");

    /**
     * A percent-encoding that a later decoding could turn into a slash, backslash, percent sign or control
     * character.
     */
    @NotNull
    private static final Pattern DANGEROUS_ESCAPE = Pattern.compile("%(?:[01][0-9a-f]|2f|5c|25|7f)");

    /**
     * Prevents instantiation; the class only holds static helpers.
     */
    private ReturnPath() {
    }

    /**
     * Checks a return path a browser sent.
     *
     * @param path the path, or {@code null}
     * @return the path, or {@code null} if none was given
     * @throws ApiException with status 422 if the path could lead anywhere but a page of this server
     */
    @Nullable
    public static String checked(@Nullable final String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        if (!safe(path)) {
            throw ApiException.invalid("The return path must be a page of this server, such as /account");
        }
        return path;
    }

    /**
     * Tells whether a return path can only lead to a page of this server.
     *
     * @param path the path
     * @return {@code true} if it is a safe return path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public static boolean safe(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        if (path.length() > MAX_LENGTH || !path.startsWith("/") || path.startsWith("//")
                || !ALLOWED.matcher(path).matches()
                || DANGEROUS_ESCAPE.matcher(path.toLowerCase(Locale.ROOT)).find()) {
            return false;
        }
        final URI uri;
        try {
            uri = new URI(path);
        } catch (final URISyntaxException exception) {
            return false;
        }
        final String route = uri.getRawPath();
        return uri.getScheme() == null && uri.getRawAuthority() == null && route != null && route.startsWith("/")
                && !route.equals("/api") && !route.startsWith("/api/");
    }

    /**
     * Adds a query parameter to a return path.
     *
     * @param path  the checked return path
     * @param query the parameter, already encoded, such as {@code confirmed=keycloak}
     * @return the path with the parameter
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String with(@NotNull final String path, @NotNull final String query) {
        return Objects.requireNonNull(path, "path") + (path.indexOf('?') < 0 ? "?" : "&")
                + Objects.requireNonNull(query, "query");
    }
}
