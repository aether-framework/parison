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

package de.splatgames.parison.server.identity.secondfactor.service;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.secondfactor.persistence.RecoveryCodeEntity;
import de.splatgames.parison.server.identity.secondfactor.persistence.RecoveryCodeRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The recovery codes of an account: ten single-use codes for signing in when the authenticator app or passkey is
 * not at hand.
 *
 * <h2>Codes</h2>
 * A code is ten characters of the Base32 alphabet from {@link SecureRandom} (50 bits), shown as two groups of five,
 * such as {@code K7QXM-2RTPA}; it is typed with or without the dash, in any case. Only a salted PBKDF2-HMAC-SHA256
 * hash of each code is stored, with {@value #ITERATIONS} iterations: far fewer than for passwords, because a code is
 * random rather than chosen, so the iterations need not make up for a guessable secret, and checking a typed code
 * against ten hashes stays fast.
 *
 * <h2>Rules</h2>
 * Making codes replaces all earlier ones. A code works once; a used code keeps its row, so the account page can say
 * how many are left. The service writes no security log entry; its callers do. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class RecoveryCodes {

    /**
     * How many codes are made at a time.
     */
    public static final int COUNT = 10;

    /**
     * The length of a code without its dash.
     */
    public static final int LENGTH = 10;

    /**
     * The PBKDF2 iterations of a code's hash.
     */
    static final int ITERATIONS = 10_000;

    /**
     * The alphabet of codes, Base32 of RFC 4648.
     */
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    /**
     * The source of codes.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Hashes and checks codes.
     */
    @NotNull
    private final Pbkdf2PasswordEncoder encoder = new Pbkdf2PasswordEncoder("", 16, ITERATIONS,
            Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);

    /**
     * Stores the codes.
     */
    @NotNull
    private final RecoveryCodeRepository codes;

    /**
     * The source of time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param codes stores the codes
     * @param clock the source of time
     * @throws NullPointerException if an argument is {@code null}
     */
    public RecoveryCodes(@NotNull final RecoveryCodeRepository codes, @NotNull final Clock clock) {
        this.codes = Objects.requireNonNull(codes, "codes");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Makes ten new codes for an account, replacing all earlier ones.
     *
     * @param user the account
     * @return the codes as the person sees them, such as {@code K7QXM-2RTPA}; they are not stored and cannot be
     *         shown again
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<String> create(@NotNull final UserEntity user) {
        this.codes.deleteByUser(Objects.requireNonNull(user, "user").id());
        final Instant now = this.clock.instant();
        final List<String> made = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            final StringBuilder code = new StringBuilder(LENGTH + 1);
            for (int c = 0; c < LENGTH; c++) {
                if (c == LENGTH / 2) {
                    code.append('-');
                }
                code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            made.add(code.toString());
            this.codes.save(new RecoveryCodeEntity(UUID.fromString(OrderedIds.next(this.clock)), user.id(),
                    this.encoder.encode(normalize(code.toString())), now));
        }
        return List.copyOf(made);
    }

    /**
     * Uses up a code of an account.
     *
     * @param user  the account
     * @param typed the code the person typed
     * @return {@code true} if it was an unused code of the account, which is now used
     */
    @Transactional
    public boolean use(@NotNull final UserEntity user, @NotNull final String typed) {
        final String code = normalize(Objects.requireNonNull(typed, "typed"));
        if (code.length() != LENGTH || !code.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0)) {
            return false;
        }
        for (final RecoveryCodeEntity stored : this.codes.lockUnused(Objects.requireNonNull(user, "user").id())) {
            if (this.encoder.matches(code, stored.codeHash())) {
                stored.use(this.clock.instant());
                return true;
            }
        }
        return false;
    }

    /**
     * Tells how many codes of an account are unused, of how many, and when they were made.
     *
     * @param user the account
     * @return the count; {@code total} is 0 when the account has no codes
     */
    @NotNull
    @Transactional(readOnly = true)
    public Count count(@NotNull final UserEntity user) {
        final List<RecoveryCodeEntity> all = this.codes.findByUserId(Objects.requireNonNull(user, "user").id());
        final Optional<Instant> made = all.stream().map(RecoveryCodeEntity::createdAt)
                .max(Comparator.naturalOrder());
        return new Count((int) all.stream().filter(code -> code.usedAt() == null).count(), all.size(),
                made.orElse(null));
    }

    /**
     * Removes every code of an account.
     *
     * @param user the account
     * @return how many codes were removed
     */
    @Transactional
    public int clear(@NotNull final UserEntity user) {
        return this.codes.deleteByUser(Objects.requireNonNull(user, "user").id());
    }

    /**
     * Brings a typed code into the stored form: upper case, without spaces and dashes.
     *
     * @param typed the typed code
     * @return the normalized code
     */
    @NotNull
    static String normalize(@NotNull final String typed) {
        return typed.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    /**
     * How many recovery codes an account has.
     *
     * @param left      how many are unused
     * @param total     how many were made, 0 if none
     * @param createdAt when they were made, or {@code null} if none were
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Count(int left, int total, @Nullable Instant createdAt) {
    }
}
