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

package de.splatgames.parison.server.identity.agent.service.key;

import java.security.SecureRandom;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;

/**
 * The secrets of connection keys: how one is made and recognized.
 *
 * <p>A secret is {@value #PREFIX} followed by 32 random bytes in unpadded base64url. Only its hash is stored,
 * made by {@link de.splatgames.parison.server.identity.agent.authorization.token.TokenHashes#hash(String)} like every
 * other credential of the agents' sign-in. A list shows the first {@value #HINT_LENGTH} characters, which are the
 * prefix and four random characters, so a person tells keys apart without the secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KeySecrets {

    /**
     * What every key's secret starts with.
     */
    @NotNull
    public static final String PREFIX = "mcp_key_";

    /**
     * How many characters of a secret a list shows.
     */
    public static final int HINT_LENGTH = 12;

    /**
     * The random bytes of a secret.
     */
    private static final int SECRET_BYTES = 32;

    /**
     * Makes the secrets.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private KeySecrets() {
    }

    /**
     * Makes a new secret.
     *
     * @return the secret
     */
    @NotNull
    public static String create() {
        final byte[] bytes = new byte[SECRET_BYTES];
        RANDOM.nextBytes(bytes);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Tells whether a credential has the form of a key's secret.
     *
     * @param credential what a client sent
     * @return whether it starts with {@value #PREFIX} and has random characters after it
     */
    public static boolean looksLikeKey(@NotNull final String credential) {
        return credential.startsWith(PREFIX) && credential.length() > PREFIX.length();
    }

    /**
     * Returns the part of a secret a list shows.
     *
     * @param secret the secret
     * @return its first {@value #HINT_LENGTH} characters
     */
    @NotNull
    public static String hint(@NotNull final String secret) {
        return secret.substring(0, Math.min(HINT_LENGTH, secret.length()));
    }
}
