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

import de.splatgames.parison.server.identity.provider.service.signin.ProviderAccounts;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The result of an administrator's test sign-in, handed to {@link ProviderTests} to keep.
 *
 * <p>It holds what the provider said, never a token.
 *
 * @param provider the provider key
 * @param at       when the test ended
 * @param problem  the code of the refusal, or {@code null} if the provider's answer checked out
 * @param message  what went wrong, or {@code null}
 * @param claims   what the provider said, or {@code null} if its answer did not check out
 * @param preview  what a real sign-in with the provider account would do, or {@code null} without claims
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProviderTest(@NotNull String provider,
                           @NotNull Instant at,
                           @Nullable String problem,
                           @Nullable String message,
                           @Nullable ProviderClaims claims,
                           @Nullable ProviderAccounts.Preview preview) implements Serializable {

    /**
     * Checks the parts.
     *
     * @throws NullPointerException if a required part is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProviderTest {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(at, "at");
    }
}
