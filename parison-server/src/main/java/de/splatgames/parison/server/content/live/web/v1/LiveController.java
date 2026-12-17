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

package de.splatgames.parison.server.content.live.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.live.service.LiveProtocol;
import de.splatgames.parison.server.content.live.service.access.LiveAccessService;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Opens the live channel: the WebSocket handshake at {@code /api/v1/live}.
 *
 * <p>The handshake is an ordinary request through the security filters, so only a signed-in browser reaches it. It
 * then has to show that it comes from Parison's own page: its {@code Origin} must be the server's origin, and the
 * query parameter {@code csrf} must repeat the value of the {@code XSRF-TOKEN} cookie, which a page of another site
 * cannot read. A handshake with an API token is refused; tools use the REST endpoints. Only then is the request
 * upgraded, with the subprotocol {@value LiveProtocol#SUBPROTOCOL}; everything after that is the hub's.
 *
 * <p>The server's origin is its configured public address. Without one it is the scheme and host the request was sent
 * to; behind a proxy that ends TLS, the request reaches the server over plain HTTP, and the browser's {@code https}
 * origin then matches only once the public address is set (or the server is marked secure), which is why a server
 * behind such a proxy sets its public address.
 *
 * <p>A browser does not see why a handshake was refused; {@code GET /api/v1/live/admission} answers the same
 * questions as a plain request, so the client can tell an ended session from a passing failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Live channel", description = "The WebSocket over which open documents are kept live.")
@RestController
@RequestMapping(path = "/api/v1/live")
public class LiveController {

    /**
     * The cookie that holds the CSRF token.
     */
    @NotNull
    private static final String CSRF_COOKIE = "XSRF-TOKEN";

    /**
     * The hub.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * Resolves the person of the request.
     */
    @NotNull
    private final LiveAccessService access;

    /**
     * Knows the server's public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the controller.
     *
     * @param hub      the hub
     * @param access   resolves the person of the request
     * @param settings knows the server's public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public LiveController(@NotNull final LiveHub hub,
                          @NotNull final LiveAccessService access,
                          @NotNull final ServerSettings settings) {
        this.hub = Objects.requireNonNull(hub, "hub");
        this.access = Objects.requireNonNull(access, "access");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Checks the handshake and upgrades the request to the live channel's WebSocket.
     *
     * @param csrf     the value of the {@code XSRF-TOKEN} cookie, or {@code null} if the request has none
     * @param request  the handshake request
     * @param response the response the container writes the upgrade to
     * @throws ApiException with status 400 if the request is no WebSocket handshake for the subprotocol, 401 if
     *                      nobody is signed in, 403 for an API token, another origin or a missing or wrong CSRF
     *                      token, or 429 if the person holds the most connections allowed
     */
    @Operation(summary = "Opens the live channel", description = "Upgrades the request to a WebSocket with the "
            + "subprotocol " + LiveProtocol.SUBPROTOCOL + ", over which the browser subscribes to the documents it "
            + "has open, sends and receives operations in the order the server gives them, catches up on missed "
            + "operations after a reconnect, and shares presence: who has which document open, with a selection, "
            + "a cursor and a viewport the module defines. Every message is one JSON object in a text frame, with "
            + "its type in the field t; the first message is the server's welcome with the protocol version, the "
            + "connection id, the heartbeat interval and the limits. A document the person cannot read is refused "
            + "exactly like one that does not exist. Only a signed-in browser on the server's own origin may open "
            + "it: the Origin header must name the server, the query parameter csrf must repeat the XSRF-TOKEN "
            + "cookie, and API tokens are refused. The query parameter person may carry the login name of the "
            + "person the channel is opened for; under somebody else's session the handshake is then refused "
            + "with 401. A person may hold at most 16 connections; a message may have at "
            + "most 64 KiB, and a connection may send 60 messages per second on average, with bursts of 240.")
    @ApiResponse(responseCode = "101", description = "The request was upgraded to the live channel.")
    @ApiResponse(responseCode = "400", description = "The request is no WebSocket handshake, or it does not ask for "
            + "the subprotocol " + LiveProtocol.SUBPROTOCOL + ".")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in, or the query parameter person names "
            + "somebody else than the signed-in person (urn:parison:problem:other-person).")
    @ApiResponse(responseCode = "403", description = "The request carries an API token, comes from another origin, "
            + "lacks the CSRF token, or the person still has to agree to a legal document "
            + "(urn:parison:problem:legal-agreement-required).")
    @ApiResponse(responseCode = "429", description = "The person already holds as many live connections as allowed.")
    @GetMapping
    public void open(@Parameter(description = "The value of the XSRF-TOKEN cookie, repeated to prove that the "
                             + "request comes from Parison's own page.", in = ParameterIn.QUERY, required = true)
                     @Nullable @RequestParam(name = "csrf", required = false) final String csrf,
                     @NotNull final HttpServletRequest request,
                     @NotNull final HttpServletResponse response) {
        if (this.access.viaApiToken()) {
            throw ApiException.forbidden("The live channel needs a browser session; tools use the REST endpoints");
        }
        final LivePerson person = this.access.current();
        if (!"websocket".equalsIgnoreCase(request.getHeader("Upgrade"))) {
            throw ApiException.badRequest("Open the live channel as a WebSocket");
        }
        if (!asksFor(Collections.list(request.getHeaders("Sec-WebSocket-Protocol")))) {
            throw ApiException.badRequest("Ask for the WebSocket subprotocol " + LiveProtocol.SUBPROTOCOL);
        }
        if (!sameOrigin(request.getHeader("Origin"), request.isSecure(), request.getHeader("Host"),
                this.settings.publicUrl())) {
            throw ApiException.forbidden("The live channel only opens from the server's own page");
        }
        if (!matches(csrf, cookie(request.getCookies(), CSRF_COOKIE))) {
            throw ApiException.forbidden("The CSRF token is missing or wrong; send the XSRF-TOKEN cookie as csrf");
        }
        final HttpSession session = request.getSession(false);
        if (session == null) {
            throw ApiException.unauthorized("The live channel needs a browser session");
        }
        if (!this.hub.admits(person.id())) {
            throw ApiException.tooManyRequests("Too many live connections are open; close a tab first");
        }
        final ServerContainer container = (ServerContainer) request.getServletContext()
                .getAttribute(ServerContainer.class.getName());
        if (container == null) {
            throw new IllegalStateException("The servlet container offers no WebSocket support");
        }
        final String sessionId = session.getId();
        final ServerEndpointConfig config = ServerEndpointConfig.Builder.create(LiveSocket.class, "/api/v1/live")
                .subprotocols(List.of(LiveProtocol.SUBPROTOCOL))
                .configurator(new Endpoints(new LiveSocket(this.hub, person, sessionId)))
                .build();
        try {
            container.upgradeHttpToWebSocket(request, response, config, Map.of());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final DeploymentException exception) {
            throw new IllegalStateException("The live channel's endpoint cannot be deployed", exception);
        }
    }

    /**
     * Tells whether a handshake of the signed-in browser would be admitted, answering what a refused handshake does
     * not tell the browser.
     *
     * @throws ApiException with status 401 if nobody is signed in, 403 for an API token, or 429 if the person holds
     *                      the most connections allowed
     */
    @Operation(summary = "Tells whether the live channel would open", description = "Answers with 204 when the "
            + "signed-in browser may open the live channel now. A browser learns nothing about a refused WebSocket "
            + "handshake, so the client asks here after handshakes failed: 401 means the session ended, 403 that the "
            + "request is no browser session or, with the problem type urn:parison:problem:legal-agreement-required, "
            + "that the person has to agree to a legal document first, 429 that the person holds as many "
            + "live connections as allowed.")
    @ApiResponse(responseCode = "204", description = "A handshake would be admitted.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The request carries an API token, or the person still "
            + "has to agree to a legal document (urn:parison:problem:legal-agreement-required).")
    @ApiResponse(responseCode = "429", description = "The person already holds as many live connections as allowed.")
    @GetMapping("/admission")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void admission() {
        if (this.access.viaApiToken()) {
            throw ApiException.forbidden("The live channel needs a browser session; tools use the REST endpoints");
        }
        if (!this.hub.admits(this.access.current().id())) {
            throw ApiException.tooManyRequests("Too many live connections are open; close a tab first");
        }
    }

    /**
     * Tells whether the handshake asks for the protocol's subprotocol.
     *
     * @param headers the values of the {@code Sec-WebSocket-Protocol} headers
     * @return {@code true} if one of the comma-separated names is {@value LiveProtocol#SUBPROTOCOL}
     */
    static boolean asksFor(@NotNull final List<String> headers) {
        for (final String header : headers) {
            for (final String name : header.split(",", -1)) {
                if (name.trim().equals(LiveProtocol.SUBPROTOCOL)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tells whether the origin of a handshake is the server's own.
     *
     * @param origin    the {@code Origin} header, or {@code null}
     * @param secure    whether the request came over HTTPS
     * @param host      the {@code Host} header, or {@code null}
     * @param publicUrl the server's public address, if set
     * @return {@code true} if the origin names the public address or the scheme and host the request was sent to
     */
    static boolean sameOrigin(@Nullable final String origin,
                              final boolean secure,
                              @Nullable final String host,
                              @NotNull final Optional<URI> publicUrl) {
        final String given = normalize(origin);
        if (given == null) {
            return false;
        }
        if (publicUrl.isPresent() && given.equals(normalize(publicUrl.get().toString()))) {
            return true;
        }
        return host != null && given.equals(normalize((secure ? "https://" : "http://") + host));
    }

    /**
     * Writes an origin in one form: lower-case scheme and host, the port only where it is not the scheme's default.
     *
     * @param text an origin or a URL, or {@code null}
     * @return the origin, or {@code null} if the text is no http or https address
     */
    @Nullable
    static String normalize(@Nullable final String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        final URI uri;
        try {
            uri = URI.create(text.trim());
        } catch (final IllegalArgumentException exception) {
            return null;
        }
        final String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        if (uri.getHost() == null || !("http".equals(scheme) || "https".equals(scheme))) {
            return null;
        }
        final int port = uri.getPort();
        final boolean standard = port == -1 || ("http".equals(scheme) && port == 80)
                || ("https".equals(scheme) && port == 443);
        return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (standard ? "" : ":" + port);
    }

    /**
     * Compares the sent CSRF token with the cookie in constant time.
     *
     * @param sent   the token the request repeats, or {@code null}
     * @param cookie the cookie's value, or {@code null}
     * @return {@code true} if both are present, not empty and equal
     */
    static boolean matches(@Nullable final String sent, @Nullable final String cookie) {
        if (sent == null || cookie == null || sent.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(sent.getBytes(StandardCharsets.UTF_8), cookie.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Finds a cookie's value.
     *
     * @param cookies the request's cookies, or {@code null} if it has none
     * @param name    the cookie name
     * @return the value, or {@code null} if there is no such cookie
     */
    @Nullable
    private static String cookie(@Nullable final Cookie[] cookies, @NotNull final String name) {
        if (cookies == null) {
            return null;
        }
        for (final Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * Hands the container the one endpoint made for a handshake.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Endpoints extends ServerEndpointConfig.Configurator {

        /**
         * The endpoint of the socket.
         */
        @NotNull
        private final LiveSocket socket;

        /**
         * Creates the configurator.
         *
         * @param socket the endpoint of the socket
         */
        private Endpoints(@NotNull final LiveSocket socket) {
            this.socket = socket;
        }

        /**
         * Returns the endpoint made for the handshake.
         *
         * @param <T>   the endpoint type
         * @param clazz the endpoint class
         * @return the endpoint
         */
        @NotNull
        @Override
        public <T> T getEndpointInstance(@NotNull final Class<T> clazz) {
            return clazz.cast(this.socket);
        }
    }
}
