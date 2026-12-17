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

package de.splatgames.parison.server.identity.account.service.signin;

import de.splatgames.parison.server.identity.account.service.AccountState;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * What a one-time link is for, where it leads and how long it lasts by default.
 *
 * <p>The names are stored and sent by the API; they never change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OneTimeLinks
 */
public enum LinkPurpose {

    /**
     * An invitation into an {@linkplain AccountState#INVITED invited} account: its person chooses how to sign in.
     * Seven days by default, so it survives a weekend.
     */
    INVITE("/join/", Duration.ofDays(7)),

    /**
     * A password reset of an {@linkplain AccountState#ACTIVE active} account, created by an administrator. One hour
     * by default, since the administrator passes it on at once; a reset sent by email lasts shorter.
     */
    RESET("/reset/", Duration.ofHours(1)),

    /**
     * A password reset printed by {@code admin reset-link} on the host, for a person who cannot get in any other way.
     * One hour.
     */
    RECOVERY("/reset/", Duration.ofHours(1));

    /**
     * The path of the page the link opens, before the token.
     */
    @NotNull
    private final String path;

    /**
     * The default lifetime.
     */
    @NotNull
    private final Duration lifetime;

    /**
     * Creates a purpose.
     *
     * @param path     the path of the page, before the token
     * @param lifetime the default lifetime
     */
    LinkPurpose(@NotNull final String path, @NotNull final Duration lifetime) {
        this.path = path;
        this.lifetime = lifetime;
    }

    /**
     * Returns the path of the page the link opens, before the token, such as {@code /join/}.
     *
     * @return the path, starting and ending with a slash
     */
    @NotNull
    public String path() {
        return this.path;
    }

    /**
     * Returns the default lifetime of a link with this purpose.
     *
     * @return the lifetime
     */
    @NotNull
    public Duration lifetime() {
        return this.lifetime;
    }
}
