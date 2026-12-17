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

import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Decides under which origin the sign-in of agents and their endpoint answer a request, and which origins are the
 * server's own.
 *
 * <p>The issuer of the authorization server, the resource tokens are bound to, the address of the consent page and
 * every address the metadata lists are built from the request's scheme, host and port. Behind a proxy that ends TLS
 * those are the proxy's inner address, and a forged {@code Host} header could change them. When an administrator set
 * a public address ({@link ServerSettings#publicUrl()}), this filter answers scheme, host, port and the request URL
 * from it instead, so every one of those addresses is the public one, whatever the request said. Without a public
 * address the request's own values stand, which is right for a server reached directly, as in development or on a
 * local network.
 *
 * <p>A request that reaches the server over a local address is the exception: its {@code Host} names this machine
 * ({@code localhost}, a name below {@code .localhost}, a loopback address, or the address of the network interface the
 * request arrived on), as for a program on the same machine or a service next to it that talks to Parison without a
 * round trip through the internet. Such a request keeps its own values, so the metadata, the challenge and the issuer
 * name the address the client asked through, as a client checks they do (RFC 9728 section 3.3, RFC 8414 section 3.3).
 * A name a client cannot make up for another server: a page on a foreign site that rebound its name to this server
 * still sends that foreign name and is not local.
 *
 * <p>Every origin the server answers under names the same resource. {@link #own(ServerSettings, HttpServletRequest,
 * String)} tells which origins those are for a request: the public address, the origin the request is served under,
 * and the local addresses on the port the request arrived at. A token bound to any of them is accepted under any of
 * them, so a token issued over the public address works on the same server reached locally, and the other way round;
 * an origin outside that set is foreign and never accepted.
 *
 * <p>The filter runs first in the filter chains of the authorization server and of the agents' endpoint, and only
 * there; the rest of the server keeps the request as it came.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PublicOrigin extends OncePerRequestFilter {

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the filter.
     *
     * @param settings knows the public address
     */
    public PublicOrigin(@NotNull final ServerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the origin pages and links name for a request: the public address when one is set, otherwise the
     * request's own scheme, host and port.
     *
     * @param settings knows the public address
     * @param request  the request
     * @return the origin, such as {@code https://parison.example.com}, without a trailing slash
     */
    @NotNull
    public static String origin(@NotNull final ServerSettings settings, @NotNull final HttpServletRequest request) {
        final Optional<URI> url = settings.publicUrl();
        if (url.isPresent()) {
            return originOf(url.get());
        }
        return requestOrigin(request);
    }

    /**
     * Returns the origin the sign-in of agents and their endpoint answer a request under: the request's own for a
     * request that arrived over a {@linkplain #local(HttpServletRequest) local address}, otherwise
     * {@link #origin(ServerSettings, HttpServletRequest)}.
     *
     * @param settings knows the public address
     * @param request  the request
     * @return the origin, without a trailing slash
     */
    @NotNull
    public static String served(@NotNull final ServerSettings settings, @NotNull final HttpServletRequest request) {
        return local(request) ? requestOrigin(request) : origin(settings, request);
    }

    /**
     * Tells whether a request arrived over a local address: whether its host names this machine.
     *
     * @param request the request
     * @return {@code true} for {@code localhost}, a name below {@code .localhost}, a loopback address or the address
     *         of the interface the request arrived on
     */
    public static boolean local(@NotNull final HttpServletRequest request) {
        return localHost(request.getServerName(), request);
    }

    /**
     * Tells whether an origin is one of the server's own for a request: the public address, the origin the request
     * is {@linkplain #served(ServerSettings, HttpServletRequest) served under}, or a local address (as
     * {@link #local(HttpServletRequest)} judges hosts) on the port the request arrived at, over {@code http} or
     * {@code https}.
     *
     * @param settings knows the public address
     * @param request  the request
     * @param origin   the origin to judge, such as the value of an {@code Origin} header or the front of a token's
     *                 audience; {@code null} is never one
     * @return {@code true} if the origin is the server's own
     */
    public static boolean own(@NotNull final ServerSettings settings,
                              @NotNull final HttpServletRequest request,
                              @Nullable final String origin) {
        if (origin == null || origin.isBlank()) {
            return false;
        }
        final String given = origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin;
        if (given.equalsIgnoreCase(served(settings, request))) {
            return true;
        }
        final Optional<URI> url = settings.publicUrl();
        if (url.isPresent() && given.equalsIgnoreCase(originOf(url.get()))) {
            return true;
        }
        final URI uri;
        try {
            uri = new URI(given);
        } catch (final URISyntaxException notAnOrigin) {
            return false;
        }
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        final boolean web = "http".equals(scheme) || "https".equals(scheme);
        final boolean bare = uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null
                && (uri.getRawPath() == null || uri.getRawPath().isEmpty());
        if (!web || !bare) {
            return false;
        }
        final int port = uri.getPort() != -1 ? uri.getPort() : ("https".equals(scheme) ? 443 : 80);
        return port == request.getLocalPort() && localHost(uri.getHost(), request);
    }

    /**
     * Returns which origins are the server's own for the request being handled on this thread, as
     * {@link #own(ServerSettings, HttpServletRequest, String)} judges them. Where no request is bound to the thread,
     * only the issuer counts.
     *
     * @param settings knows the public address
     * @param issuer   the issuer the authorization server answers the request under, an origin
     * @return the test of an origin
     */
    @NotNull
    public static Predicate<String> ownOrigins(@NotNull final ServerSettings settings, @NotNull final String issuer) {
        final String bare = issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer;
        if (RequestContextHolder.getRequestAttributes() instanceof final ServletRequestAttributes attributes) {
            final HttpServletRequest request = attributes.getRequest();
            return origin -> bare.equalsIgnoreCase(origin) || own(settings, request, origin);
        }
        return bare::equalsIgnoreCase;
    }

    /**
     * Returns the origin of an address.
     *
     * @param url the address
     * @return its scheme and authority, without a trailing slash
     */
    @NotNull
    private static String originOf(@NotNull final URI url) {
        return url.getScheme() + "://" + url.getRawAuthority();
    }

    /**
     * Returns a request's own origin, from its scheme, host and port.
     *
     * @param request the request
     * @return the origin, without the port when it is the scheme's default
     */
    @NotNull
    private static String requestOrigin(@NotNull final HttpServletRequest request) {
        final String scheme = request.getScheme();
        final int port = request.getServerPort();
        final boolean defaultPort = port <= 0 || ("http".equals(scheme) && port == 80)
                || ("https".equals(scheme) && port == 443);
        return scheme + "://" + request.getServerName() + (defaultPort ? "" : ":" + port);
    }

    /**
     * Tells whether a host names this machine. Names are never looked up: only {@code localhost} and the names below
     * it count among names, and among addresses the loopback ones and the address the request arrived at.
     *
     * @param host    the host, an IPv6 address possibly in brackets, or {@code null}
     * @param request the request, whose local address counts as this machine
     * @return {@code true} if the host names this machine
     */
    private static boolean localHost(@Nullable final String host, @NotNull final HttpServletRequest request) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        final String name = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(name) || name.endsWith(".localhost")) {
            return true;
        }
        final Optional<InetAddress> address = literal(name);
        if (address.isEmpty()) {
            return false;
        }
        if (address.get().isLoopbackAddress()) {
            return true;
        }
        return literal(request.getLocalAddr()).filter(address.get()::equals).isPresent();
    }

    /**
     * Reads an address literal without looking anything up.
     *
     * @param text the text, an IPv4 or IPv6 address, the latter possibly in brackets, or {@code null}
     * @return the address, or empty if the text is no address literal
     */
    @NotNull
    private static Optional<InetAddress> literal(@Nullable final String text) {
        if (text == null || text.isEmpty()) {
            return Optional.empty();
        }
        final String bare = text.startsWith("[") && text.endsWith("]") ? text.substring(1, text.length() - 1) : text;
        try {
            return Optional.of(InetAddress.ofLiteral(bare));
        } catch (final IllegalArgumentException notAnAddress) {
            return Optional.empty();
        }
    }

    /**
     * Passes the request on, wrapped when a public address is set and the request did not arrive over a local
     * address.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the chain
     * @throws ServletException if a later filter fails
     * @throws IOException      if a later filter fails
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        final Optional<URI> url = this.settings.publicUrl();
        if (url.isPresent() && !local(request)) {
            chain.doFilter(new Public(request, url.get()), response);
        } else {
            chain.doFilter(request, response);
        }
    }

    /**
     * A request that reports the public address as its own.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Public extends HttpServletRequestWrapper {

        /**
         * The public address, an origin.
         */
        @NotNull
        private final URI url;

        /**
         * Wraps a request.
         *
         * @param request the request
         * @param url     the public address
         */
        private Public(@NotNull final HttpServletRequest request, @NotNull final URI url) {
            super(request);
            this.url = url;
        }

        /**
         * Returns the public address's scheme.
         *
         * @return {@code http} or {@code https}
         */
        @NotNull
        @Override
        public String getScheme() {
            return this.url.getScheme();
        }

        /**
         * Returns the public address's host.
         *
         * @return the host
         */
        @NotNull
        @Override
        public String getServerName() {
            return Objects.requireNonNull(this.url.getHost(), "host");
        }

        /**
         * Returns the public address's port, or the scheme's default.
         *
         * @return the port
         */
        @Override
        public int getServerPort() {
            if (this.url.getPort() != -1) {
                return this.url.getPort();
            }
            return "https".equals(this.url.getScheme()) ? 443 : 80;
        }

        /**
         * Tells whether the public address is {@code https}.
         *
         * @return {@code true} for {@code https}
         */
        @Override
        public boolean isSecure() {
            return "https".equals(this.url.getScheme());
        }

        /**
         * Returns the request's URL on the public address, without the query.
         *
         * @return the URL
         */
        @NotNull
        @Override
        public StringBuffer getRequestURL() {
            return new StringBuffer(this.url.getScheme()).append("://").append(this.url.getRawAuthority())
                    .append(this.getRequestURI());
        }
    }
}
