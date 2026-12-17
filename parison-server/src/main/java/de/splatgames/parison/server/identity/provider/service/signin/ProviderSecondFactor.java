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

import de.splatgames.parison.server.identity.provider.persistence.SignInProviderEntity;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Whether a provider's ID token shows that the provider checked a second factor.
 *
 * <p>A provider set to check a second factor itself must say so in its ID token: one of its {@code amr} values
 * (RFC 8176) or its {@code acr} value must be among the values the administrator accepts, or among
 * {@link #DEFAULTS} when they named none. The defaults are the RFC 8176 methods that are a second factor or a
 * hardware key: Entra ID sends {@code mfa} after multi-factor authentication, Keycloak {@code otp} after a one-time
 * code (with its amr mapper, the default since Keycloak 23). Installations whose provider says it only in
 * {@code acr}, such as a Keycloak level of authentication, name that value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProviderSecondFactor {

    /**
     * The values accepted when the administrator named none.
     */
    @NotNull
    @Unmodifiable
    public static final List<String> DEFAULTS = List.of("mfa", "otp", "hwk", "swk", "fido", "sc");

    /**
     * Not instantiable.
     */
    private ProviderSecondFactor() {
        throw new AssertionError("No instances");
    }

    /**
     * Tells whether a sign-in shows a second factor that the provider accepts.
     *
     * @param provider the provider
     * @param amr      the {@code amr} values of the ID token
     * @param acr      the {@code acr} value of the ID token, or {@code null}
     * @return {@code true} if one of them is accepted
     */
    public static boolean shown(@NotNull final SignInProviderEntity provider,
                                @NotNull final List<String> amr,
                                @Nullable final String acr) {
        final List<String> accepted = provider.secondFactorValues().isEmpty() ? DEFAULTS
                : provider.secondFactorValues();
        return amr.stream().anyMatch(accepted::contains) || (acr != null && accepted.contains(acr));
    }
}
