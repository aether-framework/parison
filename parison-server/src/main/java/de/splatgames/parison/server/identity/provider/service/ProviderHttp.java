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

package de.splatgames.parison.server.identity.provider.service;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestOperations;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The HTTP connections Parison makes to sign-in providers, all with timeouts, without following redirects, to
 * allowed addresses only and with a bounded answer.
 *
 * <p>A provider that does not answer within {@link #TIMEOUT} fails the step that waited for it; no connection
 * waits without a bound. Redirects are never followed, so an address the administrator typed cannot bounce a request
 * somewhere else. Before each connection the host is resolved and its addresses are checked: link-local addresses
 * (where clouds answer with their instance secrets), the unspecified and multicast addresses are always refused,
 * loopback addresses (this machine itself) unless {@code parison.providers.allow-loopback} is set, and private
 * ranges only when {@code parison.providers.allow-private-addresses} is turned off (they are allowed by default,
 * since a Keycloak in the studio's network is a main case). An answer larger than {@link #MAX_BYTES} is refused, so
 * a hostile or mistyped address cannot fill the memory. The check resolves the host itself just before the
 * connection; a name that resolves differently a moment later is not caught. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProviderHttp {

    /**
     * How long Parison waits for a provider to connect and to answer.
     */
    public static final Duration TIMEOUT = Duration.ofSeconds(10);

    /**
     * The largest answer read from a provider, 1 MiB.
     */
    public static final int MAX_BYTES = 1 << 20;

    /**
     * Reads JSON answers.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The client every connection goes through.
     */
    @NotNull
    private final HttpClient client;

    /**
     * Whether addresses of private ranges may be asked.
     */
    private final boolean allowPrivate;

    /**
     * Whether this machine's own addresses may be asked.
     */
    private final boolean allowLoopback;

    /**
     * Creates the component.
     *
     * @param allowPrivate  whether addresses of private ranges may be asked, from
     *                      {@code parison.providers.allow-private-addresses}
     * @param allowLoopback whether this machine's own addresses may be asked, from
     *                      {@code parison.providers.allow-loopback}
     */
    public ProviderHttp(@Value("${parison.providers.allow-private-addresses:true}") final boolean allowPrivate,
                        @Value("${parison.providers.allow-loopback:false}") final boolean allowLoopback) {
        this.allowPrivate = allowPrivate;
        this.allowLoopback = allowLoopback;
        this.client = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Returns a client for the token endpoint, with the converters and error handling Spring Security expects.
     *
     * <p>Spring Security's own default client uses the same error handler, whose registration method Spring marks for
     * removal; the warning is suppressed for the same reason.
     *
     * @return the client
     */
    @NotNull
    @SuppressWarnings("removal")
    public RestClient tokenClient() {
        return RestClient.builder().requestFactory(this.factory()).requestInterceptor(this.guard())
                .configureMessageConverters(converters -> {
                    converters.addCustomConverter(new FormHttpMessageConverter());
                    converters.addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build();
    }

    /**
     * Returns the operations for the user info endpoint, with Spring Security's error handling.
     *
     * @return the operations
     */
    @NotNull
    @SuppressWarnings("removal")
    public RestOperations operations() {
        final RestTemplate template = new RestTemplate(this.factory());
        template.getInterceptors().add(this.guard());
        template.setErrorHandler(new OAuth2ErrorResponseErrorHandler());
        return template;
    }

    /**
     * Reads a JSON document.
     *
     * @param uri         the address
     * @param accessToken an access token to send as bearer, or {@code null}
     * @return the document, or empty if the answer is {@code 404}
     * @throws ProviderHttpException if the address is not allowed, the provider cannot be reached, answers otherwise
     *                               than {@code 200} or {@code 404}, sends too much, or sends something that is no
     *                               JSON object
     */
    @NotNull
    public Optional<JsonNode> json(@NotNull final URI uri, @Nullable final String accessToken) {
        final Optional<String> body = this.text(uri, accessToken);
        if (body.isEmpty()) {
            return Optional.empty();
        }
        try {
            final JsonNode tree = JSON.readTree(body.get());
            if (tree == null || !tree.isObject()) {
                throw new ProviderHttpException("got no JSON object from " + uri.getHost());
            }
            return Optional.of(tree);
        } catch (final RuntimeException exception) {
            if (exception instanceof final ProviderHttpException known) {
                throw known;
            }
            throw new ProviderHttpException("got no JSON from " + uri.getHost());
        }
    }

    /**
     * Reads a text document.
     *
     * @param uri         the address
     * @param accessToken an access token to send as bearer, or {@code null}
     * @return the text, or empty if the answer is {@code 404}
     * @throws ProviderHttpException if the address is not allowed, the provider cannot be reached, answers otherwise
     *                               than {@code 200} or {@code 404}, or sends more than {@link #MAX_BYTES}
     */
    @NotNull
    public Optional<String> text(@NotNull final URI uri, @Nullable final String accessToken) {
        this.requireAllowed(uri);
        final HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(TIMEOUT)
                .header("Accept", "application/json").GET();
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        final HttpResponse<InputStream> response;
        try {
            response = this.client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (final IOException exception) {
            throw new ProviderHttpException("could not reach " + uri.getHost() + " ("
                    + exception.getClass().getSimpleName() + ")");
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ProviderHttpException("was interrupted while waiting for " + uri.getHost());
        }
        try (InputStream body = new Limited(response.body())) {
            if (response.statusCode() == 404) {
                return Optional.empty();
            }
            if (response.statusCode() != 200) {
                throw new ProviderHttpException("got the answer " + response.statusCode() + " from "
                        + uri.getHost());
            }
            return Optional.of(new String(body.readAllBytes(), StandardCharsets.UTF_8));
        } catch (final IOException exception) {
            throw new ProviderHttpException("got too much or a broken answer from " + uri.getHost());
        }
    }

    /**
     * Refuses an address whose host resolves to an address Parison may not ask.
     *
     * @param uri the address
     * @throws ProviderHttpException if the host is unknown or one of its addresses is not allowed
     */
    public void requireAllowed(@NotNull final URI uri) {
        final String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new ProviderHttpException("has no host to ask in " + uri);
        }
        final InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host.startsWith("[") ? host.substring(1, host.length() - 1)
                    : host);
        } catch (final UnknownHostException exception) {
            throw new ProviderHttpException("could not find the host " + host);
        }
        for (final InetAddress address : addresses) {
            if (!this.allowed(address)) {
                throw new ProviderHttpException("may not ask " + host + ", whose address is not allowed for sign-in "
                        + "providers");
            }
        }
    }

    /**
     * Tells whether an address may be asked.
     *
     * @param address the resolved address
     * @return {@code true} if it may
     */
    boolean allowed(@NotNull final InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLinkLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        if (address.isLoopbackAddress()) {
            return this.allowLoopback;
        }
        final boolean uniqueLocal = address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc;
        if (address.isSiteLocalAddress() || uniqueLocal || carrierGrade(address)) {
            return this.allowPrivate;
        }
        return true;
    }

    /**
     * Checks the form of a provider address: {@code https}, or {@code http} only to this machine, with a host and
     * without user info or fragment. Where the host resolves to is checked when it is asked.
     *
     * @param uri the address
     * @return {@code true} if its form is allowed
     */
    public static boolean allowed(@NotNull final URI uri) {
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        final String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty() || uri.getUserInfo() != null || uri.getFragment() != null) {
            return false;
        }
        return "https".equals(scheme) || ("http".equals(scheme)
                && ("localhost".equals(host) || "127.0.0.1".equals(host) || "[::1]".equals(host)));
    }

    /**
     * Tells whether an address lies in the shared range of carrier-grade NAT, {@code 100.64.0.0/10}.
     *
     * @param address the address
     * @return {@code true} if it does
     */
    private static boolean carrierGrade(@NotNull final InetAddress address) {
        final byte[] bytes = address.getAddress();
        return bytes.length == 4 && (bytes[0] & 0xff) == 100 && (bytes[1] & 0xc0) == 64;
    }

    /**
     * Returns the request factory with the timeouts.
     *
     * @return the factory
     */
    @NotNull
    private JdkClientHttpRequestFactory factory() {
        final JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(this.client);
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }

    /**
     * Returns the interceptor that checks the address before each request and bounds the answer.
     *
     * @return the interceptor
     */
    @NotNull
    private ClientHttpRequestInterceptor guard() {
        return (request, body, execution) -> {
            this.requireAllowed(request.getURI());
            return new LimitedResponse(execution.execute(request, body));
        };
    }

    /**
     * Thrown when a provider cannot be asked or answers wrongly; its message is a sentence part for the person, such
     * as {@code could not reach id.example.com (ConnectException)}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ProviderHttpException extends RuntimeException {

        /**
         * The version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         *
         * @param message what went wrong, as a sentence part
         */
        public ProviderHttpException(@NotNull final String message) {
            super(message);
        }
    }

    /**
     * A stream that fails once more than {@link #MAX_BYTES} were read from it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Limited extends FilterInputStream {

        /**
         * How many bytes were read.
         */
        private long read;

        /**
         * Wraps a stream.
         *
         * @param in the stream
         */
        private Limited(@NotNull final InputStream in) {
            super(in);
        }

        /**
         * Reads a byte.
         *
         * @return the byte, or {@code -1} at the end
         * @throws IOException if the stream fails or the limit is passed
         */
        @Override
        public int read() throws IOException {
            final int value = super.read();
            if (value >= 0) {
                this.count(1);
            }
            return value;
        }

        /**
         * Reads bytes.
         *
         * @param buffer the buffer
         * @param offset where to start in it
         * @param length how many to read at most
         * @return how many were read, or {@code -1} at the end
         * @throws IOException if the stream fails or the limit is passed
         */
        @Override
        public int read(@NotNull final byte[] buffer, final int offset, final int length) throws IOException {
            final int count = super.read(buffer, offset, length);
            if (count > 0) {
                this.count(count);
            }
            return count;
        }

        /**
         * Counts bytes read.
         *
         * @param count how many
         * @throws IOException if the limit is passed
         */
        private void count(final int count) throws IOException {
            this.read += count;
            if (this.read > MAX_BYTES) {
                throw new IOException("The provider's answer is larger than " + MAX_BYTES + " bytes");
            }
        }
    }

    /**
     * A response whose body is {@link Limited}.
     *
     * @param delegate the response
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LimitedResponse(@NotNull ClientHttpResponse delegate) implements ClientHttpResponse {

        /**
         * Returns the status.
         *
         * @return the status
         * @throws IOException if it cannot be read
         */
        @NotNull
        @Override
        public HttpStatusCode getStatusCode() throws IOException {
            return this.delegate.getStatusCode();
        }

        /**
         * Returns the status text.
         *
         * @return the text
         * @throws IOException if it cannot be read
         */
        @NotNull
        @Override
        public String getStatusText() throws IOException {
            return this.delegate.getStatusText();
        }

        /**
         * Closes the response.
         */
        @Override
        public void close() {
            this.delegate.close();
        }

        /**
         * Returns the bounded body.
         *
         * @return the body
         * @throws IOException if it cannot be read
         */
        @NotNull
        @Override
        public InputStream getBody() throws IOException {
            return new Limited(this.delegate.getBody());
        }

        /**
         * Returns the headers.
         *
         * @return the headers
         */
        @NotNull
        @Override
        public HttpHeaders getHeaders() {
            return this.delegate.getHeaders();
        }
    }
}
