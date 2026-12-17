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

package de.splatgames.parison.server.identity.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the account endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AccountViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private AccountViews() {
    }

    /**
     * A user account as the API returns it; never with the password.
     *
     * @param username      the login name
     * @param displayName   the name other users see
     * @param email         the address emails to the person go to, or {@code null} if none is known
     * @param administrator whether the user administers the server
     * @param disabled      whether the account is disabled; the same as {@code state} being {@code DISABLED}
     * @param state         {@code INVITED}, {@code ACTIVE} or {@code DISABLED}
     * @param createdAt     when the account was created
     * @param lastSignInAt  when the person last signed in, or {@code null} if never
     * @param version       the version to send with a change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "User", description = "A user account.")
    public record User(
            @Schema(description = "The login name.", example = "erik") @NotNull String username,
            @Schema(description = "The name other users see.", example = "Erik") @NotNull String displayName,
            @Schema(description = "The address emails to the person go to, in lower case; absent if none is known.",
                    example = "erik@example.com", nullable = true) @Nullable String email,
            @Schema(description = "Whether the user administers the server.") boolean administrator,
            @Schema(description = "Whether the account is disabled; the same as state DISABLED.") boolean disabled,
            @Schema(description = "INVITED: waits for its person to accept the invitation; ACTIVE: in use; "
                    + "DISABLED: switched off, with its memberships kept.", allowableValues = {"INVITED", "ACTIVE",
                "DISABLED"}) @NotNull String state,
            @Schema(description = "When the account was created.") @NotNull Instant createdAt,
            @Schema(description = "When the person last signed in; absent if never.", nullable = true)
            @Nullable Instant lastSignInAt,
            @Schema(description = "The version to send with a change.", example = "0") long version) {
    }

    /**
     * A short reference to a user, where the API says who did something.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param agent       the agent that did it for the user, or {@code null} when the user did it themselves or the
     *                    place that names the user does not say
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UserReference", description = "Who did something: a user's login and display name, and the "
            + "agent that did it for the user where one did and the place says so.")
    public record UserReference(
            @Schema(description = "The login name.", example = "erik") @NotNull String username,
            @Schema(description = "The name other users see.", example = "Erik") @NotNull String displayName,
            @Schema(description = "The agent that did it for the user; absent when the user did it themselves. A "
                    + "document's last change names it, so a client tells an agent's change from the user's own.",
                    nullable = true) @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable AgentView agent) {

        /**
         * Creates the reference of something the user did themselves.
         *
         * @param username    the login name
         * @param displayName the name other users see
         */
        public UserReference(@NotNull final String username, @NotNull final String displayName) {
            this(username, displayName, null);
        }

        /**
         * Returns the reference of the same user with the agent that acted for them.
         *
         * @param by the agent, or {@code null} when the user acted themselves
         * @return the reference
         */
        @NotNull
        public UserReference via(@Nullable final AgentView by) {
            return new UserReference(this.username, this.displayName, by);
        }
    }

    /**
     * A person a search found for someone who adds people to a project or an organization.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param member      whether the person belongs to the project or organization already
     * @param invited     whether the person was invited to the server and has not joined yet
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonToAdd", description = "A person found to add: the login and display name, never an "
            + "email address, and whether they belong already or have not joined the server yet.")
    public record PersonToAdd(
            @Schema(description = "The login name.", example = "aiko") @NotNull String username,
            @Schema(description = "The name other users see.", example = "Aiko Tanaka") @NotNull String displayName,
            @Schema(description = "Whether the person belongs to the project or organization already; they cannot "
                    + "be added again.") boolean member,
            @Schema(description = "Whether the person was invited to the server and has not accepted the "
                    + "invitation yet.") boolean invited) {
    }

    /**
     * Whether the server still needs its first administrator.
     *
     * @param required {@code true} while no account exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetupStatus", description = "Whether the server still needs its first administrator.")
    public record SetupStatus(@Schema(description = "True while no account exists.") boolean required) {
    }

    /**
     * The body that creates an account.
     *
     * @param username      the login name
     * @param displayName   the name other users see
     * @param password      the password, or {@code null} for an invited account
     * @param administrator whether the user administers the server
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateUser", description = "Creates an account.")
    public record CreateUser(
            @Schema(description = "3 to 32 lower-case letters, digits, '.', '_' and '-', starting with a letter or "
                    + "digit.", example = "erik", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String username,
            @Schema(description = "The name other users see.", example = "Erik",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String displayName,
            @Schema(description = "12 to 256 characters, not one of the most common passwords. Absent: the account "
                    + "is INVITED and its person chooses how to sign in through an invitation link.",
                    nullable = true) @Nullable String password,
            @Schema(description = "Whether the user administers the server; false if absent.")
            @Nullable Boolean administrator) {

        /**
         * Returns a bounded description without the password.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "CreateUser[" + this.username + ", administrator=" + this.administrator + "]";
        }
    }

    /**
     * The body of the setup: the first administrator and the server's public address.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param password    the password
     * @param publicUrl   the address people open the server at, or {@code null} to set it later
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Setup", description = "Creates the first administrator.")
    public record Setup(
            @Schema(description = "3 to 32 lower-case letters, digits, '.', '_' and '-', starting with a letter or "
                    + "digit.", example = "erik", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String username,
            @Schema(description = "The name other users see.", example = "Erik",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String displayName,
            @Schema(description = "12 to 256 characters, not one of the most common passwords.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String password,
            @Schema(description = "The address people open the server at: http(s), a host and an optional port. "
                    + "Links and passkeys depend on it; absent to set it later in the server settings.",
                    example = "https://parison.example.com", nullable = true) @Nullable String publicUrl) {

        /**
         * Returns a bounded description without the password.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Setup[" + this.username + ", " + this.publicUrl + "]";
        }
    }

    /**
     * The answer of the setup.
     *
     * @param user            the first administrator
     * @param recoveryCommand the command that prints a reset link on the host if the administrator is ever locked out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SetupResult", description = "The first administrator and the way back in.")
    public record SetupResult(
            @Schema(description = "The first administrator.") @NotNull User user,
            @Schema(description = "Run on the server's host to get a one-time reset link when nobody can sign in "
                    + "any more. Keep it somewhere safe.",
                    example = "java -jar parison-server.jar admin reset-link erik") @NotNull String recoveryCommand) {
    }

    /**
     * The body that changes an account; absent values stay as they are.
     *
     * @param displayName   the new display name
     * @param email         the new email address, an empty text to remove it, or {@code null} to keep it
     * @param administrator whether the user administers the server
     * @param disabled      whether the account is disabled
     * @param version       the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "UpdateUser", description = "Changes an account; absent values stay as they are.")
    public record UpdateUser(
            @Schema(description = "The new display name.") @Nullable String displayName,
            @Schema(description = "The new email address; an empty text removes it.", nullable = true)
            @Nullable String email,
            @Schema(description = "Whether the user administers the server.") @Nullable Boolean administrator,
            @Schema(description = "Whether the account is disabled; disabling ends its sessions.")
            @Nullable Boolean disabled,
            @Schema(description = "The version the client read.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Long version) {
    }

    /**
     * The body of a login.
     *
     * @param username the login name
     * @param password the password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Login", description = "Logs a browser in.")
    public record Login(
            @Schema(description = "The login name.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String username,
            @Schema(description = "The password.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String password) {

        /**
         * Returns a bounded description without the password.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Login[" + this.username + "]";
        }
    }

    /**
     * The body that changes the own password.
     *
     * @param currentPassword the current password
     * @param newPassword     the new password
     * @param revokeTokens    whether to revoke every personal API token as well, or {@code null} for no
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangePassword", description = "Changes the own password; every other session ends.")
    public record ChangePassword(
            @Schema(description = "The current password.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String currentPassword,
            @Schema(description = "The new password: 12 to 256 characters, not one of the most common passwords.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String newPassword,
            @Schema(description = "Whether to revoke every personal API token as well; false if absent.",
                    nullable = true) @Nullable Boolean revokeTokens) {

        /**
         * Returns a bounded description without the passwords.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "ChangePassword[revokeTokens=" + this.revokeTokens + "]";
        }
    }

    /**
     * The body that creates an API token.
     *
     * @param name the name of the token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateToken", description = "Creates a personal API token.")
    public record CreateToken(
            @Schema(description = "A name that says what the token is for.", example = "CI export",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String name) {
    }

    /**
     * An API token as lists return it; never with its text.
     *
     * @param id         the token id
     * @param name       the name of the token
     * @param prefix     the first characters of the token
     * @param createdAt  when the token was created
     * @param lastUsedAt when the token was last used, or {@code null} if never
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Token", description = "A personal API token, without its text.")
    public record Token(
            @Schema(description = "The token id.") @NotNull UUID id,
            @Schema(description = "The name of the token.", example = "CI export") @NotNull String name,
            @Schema(description = "The first characters of the token, to recognize it.", example = "pat_3fA9xQ2b")
            @NotNull String prefix,
            @Schema(description = "When the token was created.") @NotNull Instant createdAt,
            @Schema(description = "When the token was last used; absent if never.", nullable = true)
            @Nullable Instant lastUsedAt) {
    }

    /**
     * A token that was just created, with its text, which is shown only this once.
     *
     * @param token the token
     * @param text  the token text to send as {@code Authorization: Bearer ...}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreatedToken", description = "A new token with its text; the text is shown only this once.")
    public record CreatedToken(
            @Schema(description = "The token.") @NotNull Token token,
            @Schema(description = "The token text; store it now, it cannot be shown again.") @NotNull String text) {
    }

    /**
     * The body that creates a one-time link.
     *
     * @param purpose {@code INVITE} for an invited account, {@code RESET} for an active one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateLink", description = "Creates a one-time link into an account.")
    public record CreateLink(
            @Schema(description = "INVITE for an invited account, RESET for an active one.", allowableValues = {
                "INVITE", "RESET"}, requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String purpose) {
    }

    /**
     * A one-time link that was just created; it is shown only this once.
     *
     * @param purpose   {@code INVITE}, {@code RESET} or {@code RECOVERY}
     * @param url       the link to pass on
     * @param absolute  whether {@code url} starts with the server's public address; without one it is only the path
     * @param expiresAt when the link stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Link", description = "A one-time link; it is shown only this once and works once.")
    public record Link(
            @Schema(description = "What the link is for.", allowableValues = {"INVITE", "RESET", "RECOVERY"})
            @NotNull String purpose,
            @Schema(description = "The link to pass on. Without a public address set, only the path, to put after "
                    + "the server's address.", example = "https://parison.example.com/join/3q2-7wZ")
            @NotNull String url,
            @Schema(description = "Whether the link starts with the server's public address.") boolean absolute,
            @Schema(description = "When the link stops working.") @NotNull Instant expiresAt) {

        /**
         * Returns a bounded description without the link, so the token never reaches a log.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Link[" + this.purpose + ", expires " + this.expiresAt + "]";
        }
    }

    /**
     * The body that names a link by its token.
     *
     * @param token the token, the last part of the link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "LinkToken", description = "A one-time link's token, the last part of the link.")
    public record LinkToken(
            @Schema(description = "The token.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String token) {

        /**
         * Returns a bounded description without the token.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "LinkToken[...]";
        }
    }

    /**
     * What a working link is for and whom it leads to.
     *
     * @param purpose   {@code INVITE}, {@code RESET} or {@code RECOVERY}
     * @param user      the account it leads into
     * @param createdBy who created it, or {@code null} for the host, a deleted account or the person themselves
     * @param expiresAt when it stops working
     * @param methods   the ways the person may choose to sign in when they accept an invitation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PendingLink", description = "What a working one-time link is for and whom it leads to.")
    public record PendingLink(
            @Schema(description = "What the link is for.", allowableValues = {"INVITE", "RESET", "RECOVERY"})
            @NotNull String purpose,
            @Schema(description = "The account the link leads into.") @NotNull UserReference user,
            @Schema(description = "Who created the link; absent for the host, a deleted account or a link the person "
                    + "asked for themselves.",
                    nullable = true) @Nullable UserReference createdBy,
            @Schema(description = "When the link stops working.") @NotNull Instant expiresAt,
            @Schema(description = "The ways the person may choose to sign in when accepting an invitation, in the "
                    + "order to show them.") @NotNull List<SignInMethod> methods) {
    }

    /**
     * The body that redeems a link by choosing a password.
     *
     * @param token        the token, the last part of the link
     * @param password     the new password
     * @param revokeTokens whether to revoke every personal API token as well, or {@code null} for no
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RedeemLinkWithPassword", description = "Uses a one-time link to choose a password.")
    public record RedeemWithPassword(
            @Schema(description = "The token.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String token,
            @Schema(description = "The new password: 12 to 256 characters, not one of the most common passwords.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String password,
            @Schema(description = "Whether to revoke every personal API token as well; false if absent.",
                    nullable = true) @Nullable Boolean revokeTokens) {

        /**
         * Returns a bounded description without the token and the password.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "RedeemWithPassword[revokeTokens=" + this.revokeTokens + "]";
        }
    }

    /**
     * One way to sign in.
     *
     * @param kind  {@code PASSWORD}, {@code PASSKEY} or {@code PROVIDER}
     * @param id    identifies the method within its kind
     * @param label the name people know it by; for {@code PASSWORD} and {@code PASSKEY} the interface writes its own
     * @param icon  the icon of a provider's button, or {@code null} where the interface chooses it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SignInMethod", description = "One way to sign in.")
    public record SignInMethod(
            @Schema(description = "What kind of method it is.", allowableValues = {"PASSWORD", "PASSKEY", "PROVIDER"})
            @NotNull String kind,
            @Schema(description = "Identifies the method within its kind, such as a provider's id.",
                    example = "PASSWORD") @NotNull String id,
            @Schema(description = "The name people know it by, such as Keycloak.", example = "Password")
            @NotNull String label,
            @Schema(description = "For a provider: the name of its button's icon, such as key, building or gamepad. "
                    + "Absent for other kinds.", nullable = true, example = "key") @Nullable String icon) {
    }

    /**
     * What the sign-in page offers.
     *
     * @param methods         the ways to sign in, in the order to show them
     * @param resetByEmail    whether a forgotten password can be reset by email from the sign-in page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SignInOptions", description = "What the sign-in page offers.")
    public record SignInOptions(
            @Schema(description = "The ways to sign in, in the order to show them.")
            @NotNull List<SignInMethod> methods,
            @Schema(description = "Whether a forgotten password can be reset by email from the sign-in page: an "
                    + "email server is set up and the server knows its public address. Without it, people ask an "
                    + "administrator for a reset link.") boolean resetByEmail) {
    }

    /**
     * Asks for a reset link by email.
     *
     * @param login    the login name or the email address of the account
     * @param language the language of the email, a BCP 47 tag, or {@code null} for English
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ForgotPassword", description = "Asks for a reset link by email.")
    public record ForgotPassword(
            @Schema(description = "The login name or the email address of the account.", example = "aiko",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String login,
            @Schema(description = "The language of the email: en, de or ja; absent: en.", example = "en",
                    nullable = true) @Nullable String language) {
    }

    /**
     * Changes the own email address.
     *
     * @param email           the new address, or {@code null} or an empty text to remove it
     * @param currentPassword the current password, which proves it is really the person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeEmail", description = "Changes the own email address; needs the current password.")
    public record ChangeEmail(
            @Schema(description = "The new address; absent or empty removes it.", example = "aiko@example.com",
                    nullable = true) @Nullable String email,
            @Schema(description = "The current password.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String currentPassword) {

        /**
         * Returns a description without the password.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "ChangeEmail[...]";
        }
    }

    /**
     * A browser session of the signed-in person.
     *
     * @param id         the session's handle, not its cookie value
     * @param startedAt  when the session started
     * @param lastUsedAt when it last made a request
     * @param browser    the browser it was started from, or {@code null} if unknown
     * @param system     the operating system it was started from, or {@code null} if unknown
     * @param current    whether it is the session that asks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "OwnSession", description = "A browser session of the signed-in person.")
    public record OwnSession(
            @Schema(description = "The session's handle, to end it; not the cookie's value.",
                    example = "3fa94c0e12b7d6a1") @NotNull String id,
            @Schema(description = "When the session started.") @NotNull Instant startedAt,
            @Schema(description = "When it last made a request.") @NotNull Instant lastUsedAt,
            @Schema(description = "The browser it was started from; absent if unknown.", example = "Firefox",
                    nullable = true) @Nullable String browser,
            @Schema(description = "The operating system it was started from; absent if unknown.",
                    example = "Windows", nullable = true) @Nullable String system,
            @Schema(description = "Whether it is the session that asks.") boolean current) {
    }

    /**
     * How many sessions ended.
     *
     * @param ended the number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "EndedSessions", description = "How many sessions ended.")
    public record EndedSessions(@Schema(description = "The number of sessions that ended.", example = "2") int ended) {
    }
}
