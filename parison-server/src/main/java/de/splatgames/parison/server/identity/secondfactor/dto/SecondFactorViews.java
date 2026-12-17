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

package de.splatgames.parison.server.identity.secondfactor.dto;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of second factors, passkeys and the second step of signing in.
 *
 * <p>WebAuthn options and the browser's answers are not modeled here: they are the W3C JSON forms
 * ({@code PublicKeyCredentialCreationOptionsJSON}, {@code PublicKeyCredentialRequestOptionsJSON} and the result of
 * {@code PublicKeyCredential.toJSON()}), with binary values as base64url strings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SecondFactorViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private SecondFactorViews() {
    }

    /**
     * What a sign-in still needs after the password.
     *
     * @param step        {@code SECOND_FACTOR} or {@code SET_UP_SECOND_FACTOR}
     * @param methods     for {@code SECOND_FACTOR} the factors the person has; for {@code SET_UP_SECOND_FACTOR} those
     *                    they may set up
     * @param username    the login name of the account
     * @param displayName the account's display name
     * @param expiresAt   until when the step can be finished; afterwards the sign-in starts over
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SignInStep", description = "The step a sign-in still needs after a correct password.")
    public record SignInStep(
            @Schema(description = "SECOND_FACTOR: confirm with one of the person's second factors; "
                    + "SET_UP_SECOND_FACTOR: the server requires a second factor and the grace period is over, so one "
                    + "is set up now.", allowableValues = {"SECOND_FACTOR", "SET_UP_SECOND_FACTOR"})
            @NotNull String step,
            @Schema(description = "For SECOND_FACTOR the factors the person has, for SET_UP_SECOND_FACTOR those that "
                    + "can be set up.", example = "[\"TOTP\", \"PASSKEY\", \"RECOVERY_CODE\"]")
            @NotNull List<String> methods,
            @Schema(description = "The login name of the account.", example = "aiko") @NotNull String username,
            @Schema(description = "The account's display name.", example = "Aiko Tanaka") @NotNull String displayName,
            @Schema(description = "Until when the step can be finished; afterwards the sign-in starts over.")
            @NotNull Instant expiresAt) {
    }

    /**
     * A code typed by the person: an authenticator code or a recovery code.
     *
     * @param code the code
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CodeEntry", description = "A typed code.")
    public record CodeEntry(
            @Schema(description = "An authenticator code (six digits) or a recovery code (ten characters, with or "
                    + "without the dash).", example = "492039") @Nullable String code) {
    }

    /**
     * The first password of an account that signs in without one.
     *
     * @param newPassword the password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FirstPassword", description = "The first password of an account that signs in with a passkey or "
            + "a provider.")
    public record FirstPassword(
            @Schema(description = "The password: 12 to 256 characters, not one of the most common passwords.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String newPassword) {

        /**
         * Returns a description without the password.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "FirstPassword[]";
        }
    }

    /**
     * A proof that the person at the browser owns the account: the password or an authenticator code.
     *
     * @param password the account's password, or {@code null}
     * @param code     a code of the account's authenticator app, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "IdentityProof", description = "The password or an authenticator code; one of the two.")
    public record IdentityProof(
            @Schema(description = "The account's password.", nullable = true) @Nullable String password,
            @Schema(description = "A code of the account's authenticator app.", nullable = true)
            @Nullable String code) {
    }

    /**
     * A new secret for an authenticator app, not yet in use.
     *
     * @param secret the secret in Base32, for typing into the app
     * @param uri    the {@code otpauth://} address for the QR code and for opening the app
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TotpSetup", description = "A new secret for an authenticator app; it is used once a code of it "
            + "was confirmed.")
    public record TotpSetup(
            @Schema(description = "The secret in Base32, without spaces.", example = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP")
            @NotNull String secret,
            @Schema(description = "The otpauth address of the secret, for a QR code and for opening the app.",
                    example = "otpauth://totp/Parison:aiko?secret=JBSWY3DPEHPK3PXP&issuer=Parison&algorithm=SHA1"
                            + "&digits=6&period=30") @NotNull String uri) {

        /**
         * Describes the setup without its secret.
         *
         * @return a text without the secret
         */
        @NotNull
        @Override
        public String toString() {
            return "TotpSetup[secret hidden]";
        }
    }

    /**
     * Recovery codes, shown once.
     *
     * @param recoveryCodes the codes, or {@code null} when none were made
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RecoveryCodes", description = "Recovery codes; they are shown only this once.")
    public record RecoveryCodes(
            @Schema(description = "Ten single-use codes; absent when none were made, because the account has some "
                    + "already or signs in without a password.", example = "[\"K7QXM-2RTPA\"]", nullable = true)
            @Nullable List<String> recoveryCodes) {
    }

    /**
     * A finished sign-in that set up a second factor on the way.
     *
     * @param user          the signed-in account
     * @param recoveryCodes the account's new recovery codes, or {@code null} when none were made
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Enrolled", description = "A finished sign-in that set up a second factor on the way.")
    public record Enrolled(
            @Schema(description = "The signed-in account.") @NotNull AccountViews.User user,
            @Schema(description = "New recovery codes, shown only this once; absent when none were made.",
                    nullable = true) @Nullable List<String> recoveryCodes) {
    }

    /**
     * A passkey of the signed-in person.
     *
     * @param id         the credential id in base64url
     * @param label      the name the person gave it
     * @param createdAt  when it was added, or {@code null} if unknown
     * @param lastUsedAt when it was last used to sign in, or {@code null} if never
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Passkey", description = "A passkey of the signed-in person.")
    public record Passkey(
            @Schema(description = "The credential id in base64url.") @NotNull String id,
            @Schema(description = "The name the person gave it.", example = "Laptop") @NotNull String label,
            @Schema(description = "When it was added; absent if unknown.", nullable = true) @Nullable Instant createdAt,
            @Schema(description = "When it was last used to sign in; absent if never.", nullable = true)
            @Nullable Instant lastUsedAt) {
    }

    /**
     * A passkey that was just added.
     *
     * @param passkey       the passkey
     * @param recoveryCodes the account's new recovery codes, or {@code null} when none were made
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AddedPasskey", description = "A passkey that was just added.")
    public record AddedPasskey(
            @Schema(description = "The passkey.") @NotNull Passkey passkey,
            @Schema(description = "New recovery codes, shown only this once; absent when none were made.",
                    nullable = true) @Nullable List<String> recoveryCodes) {
    }

    /**
     * A new name for a passkey.
     *
     * @param label the name; blank for the plain "Passkey"
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PasskeyRename", description = "A new name for a passkey.")
    public record PasskeyRename(
            @Schema(description = "The name, at most 64 characters.", example = "Work laptop") @Nullable String label) {
    }

    /**
     * The state of an authenticator app.
     *
     * @param enabled whether the account has one
     * @param since   when it was set up, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TotpState", description = "Whether the account has an authenticator app.")
    public record TotpState(
            @Schema(description = "Whether the account has one.") boolean enabled,
            @Schema(description = "When it was set up; absent without one.", nullable = true) @Nullable Instant since) {
    }

    /**
     * How many recovery codes are left.
     *
     * @param left      how many are unused
     * @param total     how many were made; 0 if none
     * @param createdAt when they were made, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RecoveryCodeCount", description = "How many recovery codes are left.")
    public record RecoveryCodeCount(
            @Schema(description = "How many are unused.", example = "8") int left,
            @Schema(description = "How many were made; 0 if none.", example = "10") int total,
            @Schema(description = "When they were made; absent if none were.", nullable = true)
            @Nullable Instant createdAt) {
    }

    /**
     * How the signed-in person signs in, and whether their account is safe.
     *
     * @param password          whether the account has a password
     * @param totp              the authenticator app
     * @param recoveryCodes     the recovery codes
     * @param passkeys          the passkeys
     * @param passkeysAvailable whether passkeys can be added, which needs the server's public address
     * @param required          whether the server requires a second factor of this person
     * @param due               the deadline while the grace period runs, or {@code null}
     * @param providers         the button texts of the turned-on sign-in providers the account connected, whose own
     *                          second factor protects the sign-ins through them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AccountSecurity", description = "How the signed-in person signs in.")
    public record Security(
            @Schema(description = "Whether the account has a password.") boolean password,
            @Schema(description = "The authenticator app.") @NotNull TotpState totp,
            @Schema(description = "The recovery codes.") @NotNull RecoveryCodeCount recoveryCodes,
            @Schema(description = "The passkeys, the oldest first.") @NotNull List<Passkey> passkeys,
            @Schema(description = "Whether passkeys can be added; they need the server's public address.")
            boolean passkeysAvailable,
            @Schema(description = "Whether the server requires a second factor of this person.") boolean required,
            @Schema(description = "While a required second factor is missing: the end of the grace period. Absent "
                    + "otherwise.", nullable = true) @Nullable Instant due,
            @Schema(description = "The turned-on sign-in providers the account connected, by button text. Sign-ins "
                    + "through them are protected by the provider's own second factor.")
            @NotNull List<String> providers) {
    }
}
