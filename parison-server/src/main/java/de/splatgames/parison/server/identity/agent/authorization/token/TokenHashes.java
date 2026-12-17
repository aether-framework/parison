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

package de.splatgames.parison.server.identity.agent.authorization.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;

/**
 * The form in which agent credentials are stored: a SHA-256 hash, never the credential itself.
 *
 * <p>Every credential of an agent (code, access token, refresh token, connection key) is 32 or more random bytes, so
 * a plain, unsalted SHA-256 is enough: there is nothing to guess, and the same credential always finds its row. A
 * hash is {@value #PREFIX} followed by 43 characters of base64url.
 *
 * <p>{@link #hash(String)} digests what it is given, always: a value presented by a caller is never taken as a hash,
 * so a hash read from the database or a backup, presented as a credential, is hashed once more and finds nothing.
 * Only the storing side, which holds sign-ins whose other credentials are hashes already, keeps a stored hash as it is
 * ({@link #stored(String)}); that path never sees a presented value. Someone who reads the database gets hashes,
 * which open nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TokenHashes {

    /**
     * The start of every stored hash.
     */
    @NotNull
    public static final String PREFIX = "sha256:";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private TokenHashes() {
    }

    /**
     * Returns the stored form of a credential, always by digesting it.
     *
     * @param credential the credential as presented or issued
     * @return its hash
     */
    @NotNull
    public static String hash(@NotNull final String credential) {
        try {
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance(
                    "SHA-256").digest(credential.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java runtime has SHA-256", exception);
        }
    }

    /**
     * Returns the stored form of a value of a sign-in about to be stored: a credential digested, a hash the sign-in
     * already holds unchanged.
     *
     * <p>Only for values the server holds itself; a value a caller presented goes through {@link #hash(String)}.
     *
     * @param value an issued credential or a stored hash
     * @return the hash
     */
    @NotNull
    static String stored(@NotNull final String value) {
        return isHash(value) ? value : hash(value);
    }

    /**
     * Tells whether a value is a stored hash.
     *
     * @param value the value
     * @return {@code true} if it is one
     */
    public static boolean isHash(@NotNull final String value) {
        return value.startsWith(PREFIX);
    }
}
