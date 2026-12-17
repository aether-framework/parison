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

package de.splatgames.parison.server.workspace.organization.service;

import de.splatgames.parison.server.common.web.ApiException;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The rules for the slugs of organizations and for the provider groups that fill teams.
 *
 * <ul>
 *   <li>A slug has {@value #MIN_SLUG} to {@value #MAX_SLUG} characters {@code a-z}, {@code 0-9} and {@code -}, and
 *       starts and ends with a letter or a digit, so it reads well in an address and two spellings never name two
 *       organizations.</li>
 *   <li>A provider key has 1 to {@value #MAX_PROVIDER} characters {@code a-z}, {@code 0-9}, {@code .}, {@code _} and
 *       {@code -}.</li>
 *   <li>A group name has 1 to {@value #MAX_GROUP} characters, no control characters and no white space at either end;
 *       it is compared exactly, as the provider sends it.</li>
 * </ul>
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OrganizationRules {

    /**
     * The minimum length of a slug.
     */
    public static final int MIN_SLUG = 2;

    /**
     * The maximum length of a slug.
     */
    public static final int MAX_SLUG = 40;

    /**
     * The maximum length of a provider key.
     */
    public static final int MAX_PROVIDER = 64;

    /**
     * The maximum length of a group name.
     */
    public static final int MAX_GROUP = 256;

    /**
     * A valid slug.
     */
    @NotNull
    private static final Pattern SLUG = Pattern.compile("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?");

    /**
     * A valid provider key.
     */
    @NotNull
    private static final Pattern PROVIDER = Pattern.compile("[a-z0-9._-]+");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private OrganizationRules() {
    }

    /**
     * Returns a slug after checking it.
     *
     * @param slug the slug, or {@code null} if the request has none
     * @return the slug
     * @throws ApiException with status 422 if the slug is missing or breaks a rule
     */
    @NotNull
    @Contract("null -> fail")
    public static String slug(@Nullable final String slug) {
        if (slug == null || slug.isEmpty()) {
            throw ApiException.invalid("The short name is missing; use " + MIN_SLUG + " to " + MAX_SLUG
                    + " characters a-z, 0-9 and -");
        }
        if (slug.length() < MIN_SLUG || slug.length() > MAX_SLUG || !SLUG.matcher(slug).matches()) {
            throw ApiException.invalid("\"" + slug + "\" is no valid short name; use " + MIN_SLUG + " to " + MAX_SLUG
                    + " characters a-z, 0-9 and -, starting and ending with a letter or a digit");
        }
        return slug;
    }

    /**
     * Proposes a slug for a name: letters without accents, in lower case, with a hyphen for every run of other
     * characters.
     *
     * @param name the checked name
     * @return the proposal, or {@code null} if the name has too few Latin letters or digits to make one
     */
    @Nullable
    public static String proposeSlug(@NotNull final String name) {
        final String plain = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        final String hyphenated = plain.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        final String cut = hyphenated.length() > MAX_SLUG
                ? hyphenated.substring(0, MAX_SLUG).replaceAll("-+$", "") : hyphenated;
        return cut.length() < MIN_SLUG ? null : cut;
    }

    /**
     * Returns a provider key after checking it.
     *
     * @param provider the key, or {@code null} if the request has none
     * @return the key
     * @throws ApiException with status 422 if the key is missing or breaks a rule
     */
    @NotNull
    @Contract("null -> fail")
    public static String provider(@Nullable final String provider) {
        if (provider == null || provider.isEmpty() || provider.length() > MAX_PROVIDER
                || !PROVIDER.matcher(provider).matches()) {
            throw ApiException.invalid("The provider must be named by 1 to " + MAX_PROVIDER
                    + " characters a-z, 0-9, '.', '_' and '-'");
        }
        return provider;
    }

    /**
     * Returns a group name after checking it.
     *
     * @param group the group, or {@code null} if the request has none
     * @return the group
     * @throws ApiException with status 422 if the group is missing or breaks a rule
     */
    @NotNull
    @Contract("null -> fail")
    public static String group(@Nullable final String group) {
        if (group == null || group.isEmpty() || group.length() > MAX_GROUP) {
            throw ApiException.invalid("The group must have 1 to " + MAX_GROUP + " characters");
        }
        if (!group.strip().equals(group) || group.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("The group must not start or end with white space or hold control characters");
        }
        return group;
    }
}
