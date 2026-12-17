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

import de.splatgames.parison.server.common.security.SecretCipher;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.secondfactor.persistence.TotpSecretEntity;
import de.splatgames.parison.server.identity.secondfactor.persistence.TotpSecretRepository;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The authenticator app of an account: setting it up, checking its codes, removing it.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Setting up is two steps. {@link #newSetup(UserEntity)} makes a secret and returns it with the
 *       {@code otpauth://} address for the app, and sealed for the caller to keep in the browser's session; nothing is
 *       stored. {@link #enable(UserEntity, String, String)} stores it once the person typed a valid code, so an app
 *       that was never set up correctly never locks anyone out.</li>
 *   <li>A code is accepted from the current 30-second step and one before and after; a step is accepted once
 *       (the last accepted step is stored, and a code of it or an earlier one is refused).</li>
 *   <li>The secret is stored sealed with {@link SecretCipher}, under a purpose that names the account, so a sealed
 *       secret copied to another account's row does not open.</li>
 * </ul>
 * The service writes no security log entry; its callers do, since they know what the code was for. It is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class TotpFactor {

    /**
     * The name of the issuer that authenticator apps show above the code.
     */
    public static final String ISSUER = "Parison";

    /**
     * Stores the apps.
     */
    @NotNull
    private final TotpSecretRepository secrets;

    /**
     * Seals and opens secrets.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Knows the server's public address, which names the server in the app.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * The source of time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param secrets  stores the apps
     * @param cipher   seals and opens secrets
     * @param settings knows the server's public address
     * @param clock    the source of time
     * @throws NullPointerException if an argument is {@code null}
     */
    public TotpFactor(@NotNull final TotpSecretRepository secrets,
                      @NotNull final SecretCipher cipher,
                      @NotNull final ServerSettings settings,
                      @NotNull final Clock clock) {
        this.secrets = Objects.requireNonNull(secrets, "secrets");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells whether an account has an authenticator app.
     *
     * @param user the account
     * @return {@code true} if it has one
     */
    @Transactional(readOnly = true)
    public boolean enabled(@NotNull final UserEntity user) {
        return this.secrets.existsById(Objects.requireNonNull(user, "user").id());
    }

    /**
     * Returns when an account's authenticator app was set up.
     *
     * @param user the account
     * @return the time, or empty if it has none
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Instant> since(@NotNull final UserEntity user) {
        return this.secrets.findById(Objects.requireNonNull(user, "user").id()).map(TotpSecretEntity::createdAt);
    }

    /**
     * Makes a new secret for an account, without storing it.
     *
     * @param user the account
     * @return the secret in Base32, the address for the app, and the secret sealed for the session
     */
    @NotNull
    public Setup newSetup(@NotNull final UserEntity user) {
        final String secret = Totp.base32(Totp.newSecret());
        final String label = ISSUER + ":" + this.settings.publicUrl().map(URI::getHost)
                .map(host -> user.username() + "@" + host).orElse(user.username());
        final String uri = "otpauth://totp/" + encode(label) + "?secret=" + secret + "&issuer=" + encode(ISSUER)
                + "&algorithm=SHA1&digits=" + Totp.DIGITS + "&period=" + Totp.STEP_SECONDS;
        return new Setup(secret, uri, this.cipher.seal(purpose(user), secret));
    }

    /**
     * Stores the app of an account once a code of it was typed correctly.
     *
     * @param user   the account
     * @param sealed the sealed secret {@link #newSetup(UserEntity)} returned
     * @param code   the code the person typed
     * @throws ApiException with status 409 if the account has an app already, 422 if the code is wrong
     */
    @Transactional
    public void enable(@NotNull final UserEntity user, @NotNull final String sealed, @NotNull final String code) {
        if (this.secrets.lock(user.id()).isPresent()) {
            throw ApiException.conflict("Your account has an authenticator app already; remove it first to set up "
                    + "another one");
        }
        final String secret;
        try {
            secret = this.cipher.open(purpose(user), sealed);
        } catch (final RuntimeException exception) {
            throw ApiException.conflict("This setup belongs to another sign-in; start the setup again");
        }
        final OptionalLong step = Totp.match(Totp.fromBase32(secret), code, this.clock.instant());
        if (step.isEmpty()) {
            throw ApiException.invalid("That code is not right. Check that the app shows the code for Parison, and "
                    + "that the time on your phone is correct");
        }
        this.secrets.save(new TotpSecretEntity(user.id(), sealed, step.getAsLong(), this.clock.instant()));
    }

    /**
     * Checks a code of an account's app and uses up its step.
     *
     * @param user the account
     * @param code the code the person typed
     * @return {@code true} if the code was right and its step not used before; {@code false} also when the account
     *         has no app
     */
    @Transactional
    public boolean verify(@NotNull final UserEntity user, @NotNull final String code) {
        final Optional<TotpSecretEntity> stored = this.secrets.lock(Objects.requireNonNull(user, "user").id());
        if (stored.isEmpty()) {
            return false;
        }
        final TotpSecretEntity totp = stored.get();
        final OptionalLong step = Totp.match(Totp.fromBase32(this.cipher.open(purpose(user), totp.secret())),
                Objects.requireNonNull(code, "code"), this.clock.instant());
        if (step.isEmpty() || step.getAsLong() <= totp.lastStep()) {
            return false;
        }
        totp.use(step.getAsLong());
        return true;
    }

    /**
     * Removes the app of an account.
     *
     * @param user the account
     * @return 1 if it had one, else 0
     */
    @Transactional
    public int remove(@NotNull final UserEntity user) {
        final Optional<TotpSecretEntity> stored = this.secrets.lock(Objects.requireNonNull(user, "user").id());
        stored.ifPresent(this.secrets::delete);
        this.secrets.flush();
        return stored.isPresent() ? 1 : 0;
    }

    /**
     * Returns the sealing purpose of an account's secret.
     *
     * @param user the account
     * @return the purpose
     */
    @NotNull
    private static String purpose(@NotNull final UserEntity user) {
        return "totp:" + user.id();
    }

    /**
     * Percent-encodes a part of the {@code otpauth} address.
     *
     * @param text the part
     * @return the encoded part, with spaces as {@code %20}
     */
    @NotNull
    private static String encode(@NotNull final String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20").replace("%3A", ":")
                .replace("%40", "@");
    }

    /**
     * A new secret for an authenticator app.
     *
     * @param secret the secret in Base32, for typing into the app
     * @param uri    the {@code otpauth://totp/...} address, for the QR code and for opening the app
     * @param sealed the secret sealed with the server's key, to keep until the setup is confirmed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Setup(@NotNull String secret, @NotNull String uri, @NotNull String sealed) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException if a part is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Setup {
            Objects.requireNonNull(secret, "secret");
            Objects.requireNonNull(uri, "uri");
            Objects.requireNonNull(sealed, "sealed");
        }

        /**
         * Describes the setup without its secret.
         *
         * @return a text without the secret
         */
        @NotNull
        @Override
        public String toString() {
            return "Setup[secret hidden]";
        }
    }
}
