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

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.Resource;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * The signing keys of the sign-in providers, fetched once and kept, so a token check rarely asks the provider.
 *
 * <p>Each provider's key set ({@code jwks_uri}) is kept for {@link #TIME_TO_LIVE}. A token signed with a key the
 * kept set does not have makes Parison fetch the set again, as a provider that rotated its keys needs, but at most
 * once per {@link #REFRESH_INTERVAL}; a stream of tokens with made-up key ids therefore costs one fetch a minute,
 * not one per token. The key sets are fetched through {@link ProviderHttp}, with its address checks, timeouts and
 * size limit. At most {@value #MAX_PROVIDERS} key sets are kept; a provider whose key address changed gets a new one.
 * The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProviderKeys {

    /**
     * How long a fetched key set is used.
     */
    public static final Duration TIME_TO_LIVE = Duration.ofMinutes(15);

    /**
     * The shortest time between two fetches of a provider's key set.
     */
    public static final Duration REFRESH_INTERVAL = Duration.ofMinutes(1);

    /**
     * The most key sets kept.
     */
    public static final int MAX_PROVIDERS = 200;

    /**
     * Fetches the key sets.
     */
    @NotNull
    private final ProviderHttp http;

    /**
     * The key sets by provider key and key address, least recently used first.
     */
    @NotNull
    private final Map<String, JWKSource<SecurityContext>> sources = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Creates the component.
     *
     * @param http fetches the key sets
     * @throws NullPointerException if {@code http} is {@code null}
     */
    public ProviderKeys(@NotNull final ProviderHttp http) {
        this.http = Objects.requireNonNull(http, "http");
    }

    /**
     * Returns the kept key source of a provider.
     *
     * @param key        the provider key
     * @param jwkSetUri  the provider's key address
     * @return the source
     * @throws IllegalStateException if the address is no valid URL
     */
    @NotNull
    public JWKSource<SecurityContext> of(@NotNull final String key, @NotNull final String jwkSetUri) {
        final String name = key + "\u0000" + jwkSetUri;
        synchronized (this.sources) {
            final JWKSource<SecurityContext> known = this.sources.get(name);
            if (known != null) {
                return known;
            }
            final JWKSource<SecurityContext> made;
            try {
                made = JWKSourceBuilder.<SecurityContext>create(new URI(jwkSetUri).toURL(), url -> {
                    try {
                        return new Resource(this.http.text(url.toURI(), null).orElseThrow(() -> new IOException(
                                "The provider has no key set at " + url)), "application/json");
                    } catch (final URISyntaxException | ProviderHttp.ProviderHttpException exception) {
                        throw new IOException("The provider's key set cannot be read: " + exception.getMessage(),
                                exception);
                    }
                }).cache(TIME_TO_LIVE.toMillis(), ProviderHttp.TIMEOUT.toMillis()).refreshAheadCache(false)
                        .rateLimited(REFRESH_INTERVAL.toMillis()).retrying(false).outageTolerant(false).build();
            } catch (final URISyntaxException | MalformedURLException | IllegalArgumentException exception) {
                throw new IllegalStateException("The provider's key address is no URL", exception);
            }
            this.sources.put(name, made);
            while (this.sources.size() > MAX_PROVIDERS) {
                this.sources.remove(this.sources.keySet().iterator().next());
            }
            return made;
        }
    }
}
