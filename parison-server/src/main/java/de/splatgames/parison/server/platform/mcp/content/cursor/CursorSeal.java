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

package de.splatgames.parison.server.platform.mcp.content.cursor;

import de.splatgames.parison.server.common.actor.Actor;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Seals the cursors Parison hands agents for paged lists, so a cursor is useless to anyone but the person and the
 * connection that received it.
 *
 * <p>A cursor is the position of the next page in plain text, followed by an HMAC-SHA256 over the kind of list, the
 * person, the connection and the position, with a key drawn at random when the server starts. Opening a cursor checks
 * the MAC in constant time; a cursor of another person, another connection, another kind of list, a changed position
 * or an earlier run of the server does not open. The position itself is no secret: it says how far a list was read,
 * never what the list holds.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CursorSeal {

    /**
     * The MAC algorithm.
     */
    @NotNull
    private static final String ALGORITHM = "HmacSHA256";

    /**
     * Separates the position from the MAC in a cursor; never part of URL-safe Base64.
     */
    private static final char SEPARATOR = '.';

    /**
     * The longest cursor that is opened at all, so a client cannot make the server hash megabytes.
     */
    private static final int MAX_LENGTH = 1024;

    /**
     * The key of this run of the server.
     */
    @NotNull
    private final SecretKeySpec key;

    /**
     * Creates the seal with a fresh random key.
     */
    public CursorSeal() {
        final byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        this.key = new SecretKeySpec(bytes, ALGORITHM);
    }

    /**
     * Seals a position for an actor.
     *
     * @param actor    the agent and its person that receive the cursor
     * @param kind     the kind of list, such as {@code resources}; a cursor opens only for the same kind
     * @param position where the next page starts
     * @return the cursor
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code actor} is not an agent
     */
    @NotNull
    public String seal(@NotNull final Actor actor, @NotNull final String kind, @NotNull final String position) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(position, "position");
        final String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(position.getBytes(StandardCharsets.UTF_8));
        return encoded + SEPARATOR + Base64.getUrlEncoder().withoutPadding().encodeToString(this.mac(actor, kind,
                position));
    }

    /**
     * Opens a cursor an actor sends back.
     *
     * @param actor  the agent and its person that send it
     * @param kind   the kind of list the cursor must belong to
     * @param cursor the cursor, or {@code null} for the first page
     * @return the position, or empty for the first page
     * @throws NullPointerException     if {@code actor} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if the cursor was not sealed by this server for this actor and kind
     */
    @NotNull
    public Optional<String> open(@NotNull final Actor actor,
                                 @NotNull final String kind,
                                 @Nullable final String cursor) {
        Objects.requireNonNull(kind, "kind");
        if (cursor == null) {
            Objects.requireNonNull(actor, "actor");
            return Optional.empty();
        }
        final int separator = cursor.indexOf(SEPARATOR);
        if (cursor.length() > MAX_LENGTH || separator <= 0 || separator != cursor.lastIndexOf(SEPARATOR)) {
            throw unknown();
        }
        final String position;
        final byte[] mac;
        try {
            position = new String(Base64.getUrlDecoder().decode(cursor.substring(0, separator)),
                    StandardCharsets.UTF_8);
            mac = Base64.getUrlDecoder().decode(cursor.substring(separator + 1));
        } catch (final IllegalArgumentException malformed) {
            throw unknown();
        }
        if (!MessageDigest.isEqual(mac, this.mac(actor, kind, position))) {
            throw unknown();
        }
        // URL-safe Base64 leaves unused bits in its last character, so a cursor changed there can decode to the same
        // bytes; only the exact text this seal hands out is a cursor.
        if (!cursor.equals(this.seal(actor, kind, position))) {
            throw unknown();
        }
        return Optional.of(position);
    }

    /**
     * Computes the MAC of a position for an actor and a kind of list.
     *
     * @param actor    the agent and its person
     * @param kind     the kind of list
     * @param position the position
     * @return the MAC
     * @throws IllegalArgumentException if {@code actor} is not an agent
     */
    @NotNull
    private byte[] mac(@NotNull final Actor actor, @NotNull final String kind, @NotNull final String position) {
        Objects.requireNonNull(actor, "actor");
        if (actor.agent() == null) {
            throw new IllegalArgumentException("Cursors are handed to agents only");
        }
        try {
            final Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(this.key);
            final String bound = kind.length() + ":" + kind + "|" + actor.person().id() + "|"
                    + actor.agent().connectionId() + "|" + position;
            return mac.doFinal(bound.getBytes(StandardCharsets.UTF_8));
        } catch (final GeneralSecurityException missing) {
            throw new IllegalStateException("The JDK has no " + ALGORITHM, missing);
        }
    }

    /**
     * Returns the refusal of a cursor this server did not seal for the actor.
     *
     * @return the exception
     */
    @NotNull
    private static IllegalArgumentException unknown() {
        return new IllegalArgumentException("Unknown cursor; start again without one");
    }
}
