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

package de.splatgames.parison.server.identity.agent.authorization.client;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The addresses a self-registering client may send the person back to.
 *
 * <h2>Entries</h2>
 * An entry is an absolute {@code http} or {@code https} address:
 * <ul>
 *   <li>An entry ending in {@code /*} admits every address on the same scheme, host and port whose path starts with
 *       the entry's path up to and including that slash, with any query.</li>
 *   <li>Any other entry admits exactly itself, query included.</li>
 *   <li>An entry on a loopback host ({@code localhost} or {@code 127.0.0.1}) without a port admits every port, as
 *       native clients pick a free port each time they sign in.</li>
 * </ul>
 * Scheme and host compare without regard to case; paths and queries compare exactly, as written.
 *
 * <h2>What is never admitted</h2>
 * Whatever the entries say, an address is refused when it is not a plain absolute address: user information before
 * the host, a fragment, a dot segment or an encoded dot in the path, a backslash, white space or a control character
 * anywhere, a scheme other than {@code http} and {@code https}, or no host. These are the shapes that make an address
 * look like an allowed one to a person or a simple comparison while a browser goes elsewhere.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RedirectAllowlist {

    /**
     * The entries, parsed.
     */
    @NotNull
    @Unmodifiable
    private final List<Entry> entries;

    /**
     * Creates the list.
     *
     * @param entries the entries, as an administrator wrote them
     * @throws IllegalArgumentException if an entry is no plain absolute {@code http} or {@code https} address, or has
     *                                  a {@code *} anywhere but in a final {@code /*}
     * @throws NullPointerException     if {@code entries} or one of them is {@code null}
     */
    public RedirectAllowlist(@NotNull final List<String> entries) {
        this.entries = Objects.requireNonNull(entries, "entries").stream().map(Entry::parse).toList();
    }

    /**
     * Tells whether an address is admitted.
     *
     * @param address the address a client registered or asked to return to
     * @return {@code true} if it is a plain address that one entry admits
     */
    public boolean admits(@NotNull final String address) {
        final Optional<Plain> parsed = plain(address);
        return parsed.isPresent() && this.entries.stream().anyMatch(entry -> entry.admits(parsed.get()));
    }

    /**
     * Tells whether an address returns to the machine the client runs on.
     *
     * @param address the address
     * @return {@code true} if it is a plain {@code http} address on {@code localhost}, {@code 127.0.0.1} or
     *         {@code [::1]}
     */
    public static boolean isLoopback(@NotNull final String address) {
        return plain(address).filter(uri -> "http".equals(uri.scheme())
                && (isLoopbackHost(uri.host()) || "[::1]".equals(uri.host()))).isPresent();
    }

    /**
     * Returns the host of an address, in lower case.
     *
     * @param address the address
     * @return the host, or the empty string if the address is not a plain one
     */
    @NotNull
    public static String host(@NotNull final String address) {
        return plain(address).map(Plain::host).orElse("");
    }

    /**
     * Parses an address and checks that it is a plain one.
     *
     * @param address the address
     * @return the address with scheme and host in lower case, or empty if it is not plain
     */
    @NotNull
    private static Optional<Plain> plain(@NotNull final String address) {
        for (int index = 0; index < address.length(); index++) {
            final char c = address.charAt(index);
            if (c <= ' ' || c == '\\' || c == 0x7f) {
                return Optional.empty();
            }
        }
        final URI uri;
        try {
            uri = new URI(address);
        } catch (final URISyntaxException exception) {
            return Optional.empty();
        }
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        final String rawPath = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.isOpaque() || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null || hasDotSegment(rawPath)) {
            return Optional.empty();
        }
        return Optional.of(new Plain(scheme, uri.getHost().toLowerCase(Locale.ROOT), uri.getPort(),
                (rawPath.isEmpty() ? "/" : rawPath) + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())));
    }

    /**
     * Tells whether a raw path has a {@code .} or {@code ..} segment, also percent-encoded.
     *
     * @param rawPath the path as written
     * @return {@code true} if it has one
     */
    private static boolean hasDotSegment(@NotNull final String rawPath) {
        final String lower = rawPath.toLowerCase(Locale.ROOT);
        if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")) {
            return true;
        }
        for (final String segment : rawPath.split("/", -1)) {
            if (segment.equals(".") || segment.equals("..")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether a host is a loopback host.
     *
     * @param host the host in lower case
     * @return {@code true} for {@code localhost} and {@code 127.0.0.1}
     */
    private static boolean isLoopbackHost(@Nullable final String host) {
        return "localhost".equals(host) || "127.0.0.1".equals(host);
    }

    /**
     * A plain address, taken apart.
     *
     * @param scheme    the scheme, in lower case
     * @param host      the host, in lower case
     * @param port      the port, or {@code -1} if none is written
     * @param pathQuery the path as written, {@code /} if empty, followed by the query as written, if any
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Plain(@NotNull String scheme, @NotNull String host, int port, @NotNull String pathQuery) {
    }

    /**
     * One parsed entry.
     *
     * @param scheme     the scheme, in lower case
     * @param host       the host, in lower case
     * @param port       the port, or {@code -1} for the scheme's default or, on loopback, any port
     * @param pathQuery  the path and query an exact entry admits, or the path prefix of an entry ending in {@code /*}
     * @param prefix     whether the entry ends in {@code /*}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(@NotNull String scheme, @NotNull String host, int port, @NotNull String pathQuery,
                         boolean prefix) {

        /**
         * Parses an entry.
         *
         * @param text the entry
         * @return the entry
         * @throws IllegalArgumentException if it is no plain address or has a misplaced {@code *}
         */
        @NotNull
        static Entry parse(@NotNull final String text) {
            final boolean prefix = text.endsWith("/*");
            final String address = prefix ? text.substring(0, text.length() - 1) : text;
            if (address.contains("*")) {
                throw new IllegalArgumentException("A redirect allowlist entry has * only at its end, after a /: "
                        + text);
            }
            final Plain uri = plain(address).orElseThrow(() -> new IllegalArgumentException(
                    "A redirect allowlist entry is an absolute http or https address: " + text));
            return new Entry(uri.scheme(), uri.host(), uri.port(), uri.pathQuery(), prefix);
        }

        /**
         * Tells whether the entry admits a plain address.
         *
         * @param uri the plain address
         * @return {@code true} if admitted
         */
        boolean admits(@NotNull final Plain uri) {
            if (!this.scheme.equals(uri.scheme()) || !this.host.equals(uri.host())) {
                return false;
            }
            final boolean anyPort = this.port == -1 && "http".equals(this.scheme) && isLoopbackHost(this.host);
            if (!anyPort && this.port != uri.port()) {
                return false;
            }
            return this.prefix ? uri.pathQuery().startsWith(this.pathQuery) : uri.pathQuery().equals(this.pathQuery);
        }
    }
}
