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

import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a provider said about the person who signed in, after the sign-in checked out.
 *
 * <p>The provider account is named by {@code issuer} and {@code subject}. {@code email} is set only when the provider
 * sent an address; {@code emailVerified} is {@code true} only when it also said the address is verified, which Entra
 * ID never does. The record carries no token. It is serializable because a test sign-in keeps it in the
 * administrator's session.
 *
 * @param issuer        the issuer that vouches for the subject
 * @param subject       the provider's id of the person
 * @param email         the address in lower case, or {@code null}
 * @param emailVerified whether the provider said the address is verified
 * @param name          the person's name, or {@code null}
 * @param username      the person's user name there, or {@code null}
 * @param groups        the groups (or roles) the person is in, as the provider names them
 * @param tenant        the Entra ID tenant of the person, or {@code null}
 * @param sid           the provider's id of its session, or {@code null}
 * @param member        whether the person is a member of the required Discord server; {@code true} where none is
 *                      required
 * @param claims        every claim the provider sent, each value as text, for the test sign-in
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProviderClaims(@NotNull String issuer,
                             @NotNull String subject,
                             @Nullable String email,
                             boolean emailVerified,
                             @Nullable String name,
                             @Nullable String username,
                             @NotNull @Unmodifiable List<String> groups,
                             @Nullable String tenant,
                             @Nullable String sid,
                             boolean member,
                             @NotNull @Unmodifiable Map<String, String> claims) implements Serializable {

    /**
     * The longest claim value kept for the test sign-in.
     */
    private static final int MAX_VALUE = 500;

    /**
     * Checks the parts and copies the collections.
     *
     * @throws NullPointerException if a required part is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProviderClaims {
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(subject, "subject");
        groups = List.copyOf(groups);
        claims = Collections.unmodifiableMap(new LinkedHashMap<>(claims));
    }

    /**
     * Returns the name to show for the provider account: the address, else the user name, else the name.
     *
     * @return the name, or {@code null} if the provider sent none
     */
    @Nullable
    public String shownName() {
        if (this.email != null) {
            return this.email;
        }
        return this.username != null ? this.username : this.name;
    }

    /**
     * Returns the domain of the address, if it is verified.
     *
     * @return the domain in lower case, or {@code null}
     */
    @Nullable
    public String verifiedDomain() {
        if (!this.emailVerified || this.email == null || this.email.indexOf('@') < 0) {
            return null;
        }
        return this.email.substring(this.email.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Turns claims into text for the test sign-in, sorted by name.
     *
     * @param claims the claims
     * @return the claims with text values, each at most 500 characters
     */
    @NotNull
    @Unmodifiable
    public static Map<String, String> text(@NotNull final Map<String, Object> claims) {
        final Map<String, String> text = new TreeMap<>();
        claims.forEach((name, value) -> {
            final String shown = value instanceof final Instant instant ? instant.toString()
                    : String.valueOf(value);
            text.put(name, shown.length() > MAX_VALUE ? shown.substring(0, MAX_VALUE) + "…" : shown);
        });
        return text;
    }

    /**
     * Reads a claim as a list of texts: a collection of values, or a single text.
     *
     * @param value the claim's value, or {@code null}
     * @return the texts; empty if there are none
     */
    @NotNull
    @Unmodifiable
    public static List<String> texts(@Nullable final Object value) {
        if (value instanceof final Collection<?> values) {
            final List<String> texts = new ArrayList<>(values.size());
            for (final Object item : values) {
                if (item != null && !String.valueOf(item).isEmpty()) {
                    texts.add(String.valueOf(item));
                }
            }
            return List.copyOf(texts);
        }
        if (value instanceof final String single && !single.isEmpty()) {
            return List.of(single);
        }
        return List.of();
    }

    /**
     * Reads a claim as text.
     *
     * @param value the claim's value, or {@code null}
     * @return the text, or {@code null} if the claim is missing or empty
     */
    @Nullable
    public static String text(@Nullable final Object value) {
        if (value == null) {
            return null;
        }
        final String text = String.valueOf(value).strip();
        return text.isEmpty() ? null : text;
    }

    /**
     * Reads a claim as a yes or no: only {@code true} or the text {@code "true"} is a yes.
     *
     * @param value the claim's value, or {@code null}
     * @return {@code true} for a yes
     */
    public static boolean yes(@Nullable final Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    /**
     * Returns a description without the claims.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "ProviderClaims[" + this.issuer + ", " + this.subject + "]";
    }
}
