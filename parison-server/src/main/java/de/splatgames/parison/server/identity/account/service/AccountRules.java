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

package de.splatgames.parison.server.identity.account.service;

import de.splatgames.parison.server.common.web.ApiException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Checks usernames, passwords and email addresses.
 *
 * <ul>
 *   <li>A username has {@value #MIN_USERNAME} to {@value #MAX_USERNAME} characters: lower-case ASCII letters,
 *       digits, {@code .}, {@code _} and {@code -}, starting with a letter or digit. Upper case is rejected rather
 *       than folded, so two spellings never name two users.</li>
 *   <li>A password has {@value #MIN_PASSWORD} to {@value #MAX_PASSWORD} characters, counted as Unicode code points,
 *       so a password in Japanese is as long as one in English. Any character is allowed and none is required. A
 *       password that equals one of the common passwords bundled with the server, or the account's username,
 *       ignoring case, is refused. Passwords are hashed with PBKDF2, which reads the whole password, so nothing is
 *       cut off.</li>
 *   <li>An email address has at most {@value #MAX_EMAIL} characters: a local part, one {@code @} and a domain with
 *       a dot, without spaces or angle brackets. It is stored in lower case, so one address names one account.</li>
 * </ul>
 *
 * <p>The class is stateless and thread-safe; the common passwords are read once, when the class is first used.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AccountRules {

    /**
     * The minimum length of a username.
     */
    public static final int MIN_USERNAME = 3;

    /**
     * The maximum length of a username.
     */
    public static final int MAX_USERNAME = 32;

    /**
     * The maximum length of an email address, the limit of a path in SMTP.
     */
    public static final int MAX_EMAIL = 254;

    /**
     * The form of an email address in lower case: a local part, one {@code @}, a domain with at least one dot.
     */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s<>\"(),;:]{1,64}@[a-z0-9]([a-z0-9-]*[a-z0-9])?"
            + "(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+");

    /**
     * The minimum number of characters (code points) of a password.
     */
    public static final int MIN_PASSWORD = 12;

    /**
     * The maximum number of characters (code points) of a password.
     */
    public static final int MAX_PASSWORD = 256;

    /**
     * The class path resource that lists the common passwords, one per line, lower case; {@code #} starts a comment.
     */
    static final String COMMON_PASSWORDS = "common-passwords.txt";

    /**
     * The common passwords, lower case.
     */
    @NotNull
    private static final Set<String> COMMON = readCommonPasswords();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private AccountRules() {
    }

    /**
     * Returns a username after checking it.
     *
     * @param username the username, or {@code null} if the request has none
     * @return the username
     * @throws ApiException with status 422 if the username is missing or breaks a rule
     */
    @NotNull
    @Contract("null -> fail")
    public static String requireUsername(@Nullable final String username) {
        if (username == null) {
            throw ApiException.invalid("The username is missing");
        }
        if (!isValidUsername(username)) {
            throw ApiException.invalid("The username \"" + username + "\" is invalid; use " + MIN_USERNAME + " to "
                    + MAX_USERNAME + " lower-case letters, digits, '.', '_' and '-', starting with a letter or digit");
        }
        return username;
    }

    /**
     * Tells whether a text is a valid username.
     *
     * @param username the text
     * @return {@code true} if it follows the rules described on {@link AccountRules}
     */
    public static boolean isValidUsername(@NotNull final String username) {
        if (username.length() < MIN_USERNAME || username.length() > MAX_USERNAME) {
            return false;
        }
        for (int index = 0; index < username.length(); index++) {
            final char character = username.charAt(index);
            final boolean letterOrDigit = (character >= 'a' && character <= 'z') || (character >= '0'
                    && character <= '9');
            if (!letterOrDigit && (index == 0 || (character != '.' && character != '_' && character != '-'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a new password after checking it.
     *
     * @param password the password, or {@code null} if the request has none
     * @param username the username of the account the password is for
     * @return the password, unchanged
     * @throws ApiException with status 422 if the password is missing, too short, too long, a common password or the
     *                      username
     * @throws NullPointerException if {@code username} is {@code null}
     */
    @NotNull
    @Contract("null, _ -> fail")
    public static String requirePassword(@Nullable final String password, @NotNull final String username) {
        Objects.requireNonNull(username, "username");
        if (password == null) {
            throw ApiException.invalid("The password is missing");
        }
        final int length = password.codePointCount(0, password.length());
        if (length < MIN_PASSWORD) {
            throw ApiException.invalid("The password needs at least " + MIN_PASSWORD + " characters");
        }
        if (length > MAX_PASSWORD) {
            throw ApiException.invalid("The password has more than " + MAX_PASSWORD + " characters");
        }
        final String folded = password.toLowerCase(Locale.ROOT);
        if (folded.equals(username.toLowerCase(Locale.ROOT))) {
            throw ApiException.invalid("The password is the username; choose another one");
        }
        if (COMMON.contains(folded)) {
            throw ApiException.invalid("This password is one of the most common passwords, so it is guessed first; "
                    + "choose another one");
        }
        return password;
    }

    /**
     * Tells whether a password is one of the bundled common passwords, ignoring case.
     *
     * @param password the password
     * @return {@code true} if it is common
     */
    public static boolean isCommonPassword(@NotNull final String password) {
        return COMMON.contains(password.toLowerCase(Locale.ROOT));
    }

    /**
     * Reads the bundled common passwords.
     *
     * @return the passwords, lower case
     * @throws IllegalStateException if the resource is missing
     * @throws UncheckedIOException if it cannot be read
     */
    @NotNull
    private static Set<String> readCommonPasswords() {
        try (InputStream stream = AccountRules.class.getResourceAsStream(COMMON_PASSWORDS)) {
            if (stream == null) {
                throw new IllegalStateException("The list of common passwords " + COMMON_PASSWORDS
                        + " is missing next to " + AccountRules.class.getName());
            }
            final BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            return reader.lines().filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(line -> line.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        } catch (final IOException exception) {
            throw new UncheckedIOException("Cannot read the list of common passwords", exception);
        }
    }

    /**
     * Checks an email address and returns it in the form it is stored in.
     *
     * @param email the address as typed, or {@code null} or blank for none
     * @return the address stripped and in lower case, or {@code null} for none
     * @throws ApiException with status 422 if the address is no email address or longer than {@value #MAX_EMAIL}
     *                      characters
     */
    @Nullable
    @Contract("null -> null")
    public static String email(@Nullable final String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        final String checked = email.strip().toLowerCase(Locale.ROOT);
        if (checked.length() > MAX_EMAIL || !EMAIL.matcher(checked).matches()) {
            throw ApiException.invalid("\"" + (checked.length() > 60 ? checked.substring(0, 60) + "..." : checked)
                    + "\" is no email address; it looks like name@example.com");
        }
        return checked;
    }
}
