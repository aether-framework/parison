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

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a browser session signed in through a provider carries, in the session attribute {@link #ATTRIBUTE}.
 *
 * <p>The id names the {@code provider_session} row a back-channel logout finds; the ID token is kept on the server
 * only, as the hint for signing out of the provider too.
 *
 * @param provider the provider key
 * @param id       the id of the provider sign-in
 * @param idToken  the ID token of the sign-in, or {@code null} for a provider without one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProviderSessionMarker(@NotNull String provider, @NotNull UUID id, @Nullable String idToken)
        implements Serializable {

    /**
     * The session attribute that holds the marker.
     */
    public static final String ATTRIBUTE = "parison.provider.signIn";

    /**
     * Checks the parts.
     *
     * @throws NullPointerException if a required part is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProviderSessionMarker {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(id, "id");
    }

    /**
     * Returns a description without the ID token.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "ProviderSessionMarker[" + this.provider + ", " + this.id + "]";
    }
}
