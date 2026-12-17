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

package de.splatgames.parison.server.identity.provider.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of sign-in through providers.
 *
 * <p>No body ever carries a client secret or a token on its way out; a secret travels only inward, when an
 * administrator sets it, and the records that carry one leave it out of their text form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProviderViews {

    /**
     * Not instantiable; this class only groups the records.
     */
    private ProviderViews() {
    }

    /**
     * A sign-in provider as its administrator sees it.
     *
     * @param key                 the key, fixed, naming the provider in addresses and group mappings
     * @param type                {@code OIDC}, {@code ENTRA} or {@code DISCORD}
     * @param label               the text of the sign-in button
     * @param icon                the name of the button's icon
     * @param enabled             whether people may sign in with it
     * @param issuer              the issuer (OpenID Connect), the authority (Entra ID) or the base address (Discord)
     * @param clientId            the client id Parison has at the provider
     * @param secretSet           whether a client secret is stored
     * @param tenant              the Entra ID tenant, or {@code null}
     * @param allowedTenants      the Entra ID tenants whose people may sign in
     * @param guildId             the Discord server whose members may sign in, or {@code null}
     * @param requiredRole        the Discord role a member needs, or {@code null}
     * @param allowNewAccounts    whether people without an account get one at their first sign-in
     * @param allowedDomains      the email domains whose people may sign in; empty for any
     * @param requiredGroup       the group a person must be in, or {@code null}
     * @param groupsClaim         the claim carrying the groups, or {@code null} for the type's default
     * @param removeOnLoss        whether people leave this provider's teams when they lose the group
     * @param administratorGroup  the group whose members administer the server, or {@code null}
     * @param providerLogout      whether signing out of Parison also signs out of the provider
     * @param providerLogoutAvailable whether the provider offers signing out
     * @param checksSecondFactor  whether the provider checks a second factor itself, so its ID token must show one
     *                            and Parison asks for none
     * @param secondFactorValues  the {@code amr} or {@code acr} values that show a second factor; empty for the
     *                            defaults
     * @param addresses           the addresses to paste into the provider
     * @param connectedPeople     how many accounts connected an account of this provider
     * @param version             the version, sent back with a change
     * @param updatedAt           when it was last changed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SignInProvider", description = "A sign-in provider as its administrator sees it. The client "
            + "secret is never sent; secretSet tells whether one is stored.")
    public record Provider(
            @Schema(description = "The key, fixed; it names the provider in addresses and group mappings.",
                    example = "keycloak") @NotNull String key,
            @Schema(description = "The type.", allowableValues = {"OIDC", "ENTRA", "DISCORD"}) @NotNull String type,
            @Schema(description = "The text of the sign-in button.", example = "Studio Keycloak") @NotNull String label,
            @Schema(description = "The name of the button's icon.", example = "key") @NotNull String icon,
            @Schema(description = "Whether people may sign in with it.") boolean enabled,
            @Schema(description = "The issuer for OpenID Connect, the authority for Entra ID, the base address for "
                    + "Discord.", example = "https://id.example.com/realms/studio") @NotNull String issuer,
            @Schema(description = "The client id Parison has at the provider.") @NotNull String clientId,
            @Schema(description = "Whether a client secret is stored.") boolean secretSet,
            @Schema(description = "Entra ID: the tenant the sign-in goes to.", nullable = true) @Nullable String tenant,
            @Schema(description = "Entra ID: the tenant ids whose people may sign in.")
            @NotNull List<String> allowedTenants,
            @Schema(description = "Discord: the server whose members may sign in.", nullable = true)
            @Nullable String guildId,
            @Schema(description = "Discord: the role a member needs.", nullable = true) @Nullable String requiredRole,
            @Schema(description = "Whether people without an account get one at their first sign-in.")
            boolean allowNewAccounts,
            @Schema(description = "The email domains whose people may sign in, verified addresses only; empty for "
                    + "any.") @NotNull List<String> allowedDomains,
            @Schema(description = "The group a person must be in.", nullable = true) @Nullable String requiredGroup,
            @Schema(description = "The claim carrying the groups; absent for the type's default.", nullable = true)
            @Nullable String groupsClaim,
            @Schema(description = "Whether people leave this provider's teams when they lose the group.")
            boolean removeOnLoss,
            @Schema(description = "The group whose members administer the server.", nullable = true)
            @Nullable String administratorGroup,
            @Schema(description = "Whether signing out of Parison also signs out of the provider.")
            boolean providerLogout,
            @Schema(description = "Whether the provider offers signing out.") boolean providerLogoutAvailable,
            @Schema(description = "Whether the provider checks a second factor itself. Then its ID token must show "
                    + "one (amr or acr) or the sign-in is refused, and Parison asks for no second factor of its own; "
                    + "otherwise Parison asks for the person's own second factor after the provider's sign-in. "
                    + "Always false for Discord.") boolean checksSecondFactor,
            @Schema(description = "The amr or acr values that show a second factor; empty for the defaults (amr mfa, "
                    + "otp, hwk, swk, fido or sc).") @NotNull List<String> secondFactorValues,
            @Schema(description = "The addresses to paste into the provider.") @NotNull Addresses addresses,
            @Schema(description = "How many accounts connected an account of this provider.", example = "4")
            long connectedPeople,
            @Schema(description = "The version, sent back with a change.", example = "0") long version,
            @Schema(description = "When it was last changed.") @NotNull Instant updatedAt) {
    }

    /**
     * The addresses an administrator pastes into a provider.
     *
     * @param redirectUri          where the provider sends the browser back; {@code null} while the server's public
     *                             address is not set
     * @param backChannelLogoutUri where the provider reports ended sessions; {@code null} for Discord or without a
     *                             public address
     * @param signOutReturnUri     where the provider sends the browser after signing it out; {@code null} without a
     *                             public address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SignInProviderAddresses", description = "The addresses to paste into the provider. Absent while "
            + "the server's public address is not set, because they start with it.")
    public record Addresses(
            @Schema(description = "The redirect address (also called callback or reply URL).", nullable = true,
                    example = "https://parison.example.com/api/v1/sign-in/providers/keycloak/callback")
            @Nullable String redirectUri,
            @Schema(description = "The back-channel logout address. Absent for Discord, which has none.",
                    nullable = true) @Nullable String backChannelLogoutUri,
            @Schema(description = "The address to allow as return after signing out.", nullable = true)
            @Nullable String signOutReturnUri) {
    }

    /**
     * Sets up a provider. It starts turned off and admits only people who have an account.
     *
     * @param type           {@code OIDC}, {@code ENTRA} or {@code DISCORD}
     * @param key            the key, {@code [a-z0-9._-]} up to 64 characters
     * @param label          the button text; {@code null} for the type's name
     * @param icon           the icon; {@code null} for the type's
     * @param issuer         the issuer (OpenID Connect, required); the authority (Entra ID) or base address
     *                       (Discord), {@code null} for the public service
     * @param clientId       the client id
     * @param clientSecret   the client secret; required for Entra ID and Discord
     * @param tenant         Entra ID: the tenant (an id, a domain, {@code organizations} or {@code common})
     * @param allowedTenants Entra ID: the tenant ids whose people may sign in; required unless the tenant is an id
     * @param guildId        Discord: the server whose members may sign in, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CreateSignInProvider", description = "Sets up a sign-in provider. It starts turned off and "
            + "admits only people who already have an account.")
    public record CreateProvider(
            @Schema(description = "The type.", allowableValues = {"OIDC", "ENTRA", "DISCORD"}) @Nullable String type,
            @Schema(description = "The key: lower-case letters, digits, '.', '_' and '-', up to 64 characters. It "
                    + "cannot be changed.", example = "keycloak") @Nullable String key,
            @Schema(description = "The button text; the type's name if absent.", nullable = true)
            @Nullable String label,
            @Schema(description = "The button's icon; the type's if absent.", nullable = true) @Nullable String icon,
            @Schema(description = "OpenID Connect: the issuer (required); its discovery document is read when "
                    + "saving. Entra ID: the authority, absent for login.microsoftonline.com. Discord: the base "
                    + "address, absent for discord.com.", nullable = true) @Nullable String issuer,
            @Schema(description = "The client id.") @Nullable String clientId,
            @Schema(description = "The client secret; required for Entra ID and Discord, optional for a public "
                    + "OpenID Connect client.", nullable = true) @Nullable String clientSecret,
            @Schema(description = "Entra ID: the tenant id, a tenant domain, 'organizations' or 'common'.",
                    nullable = true) @Nullable String tenant,
            @Schema(description = "Entra ID: the tenant ids whose people may sign in; required unless the tenant "
                    + "is an id.", nullable = true) @Nullable List<String> allowedTenants,
            @Schema(description = "Discord: the server (guild) id whose members may sign in.", nullable = true)
            @Nullable String guildId) {

        /**
         * Returns a description without the secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "CreateProvider[" + this.type + ", " + this.key + "]";
        }
    }

    /**
     * Changes a provider. Absent values stay as they are.
     *
     * @param version            the version the change is based on
     * @param label              the button text
     * @param icon               the icon
     * @param enabled            whether people may sign in with it
     * @param issuer             the issuer, authority or base address; changing it reads the discovery document again
     * @param clientId           the client id
     * @param clientSecret       a new client secret; an empty text removes it (OpenID Connect only)
     * @param tenant             the Entra ID tenant
     * @param allowedTenants     the allowed Entra ID tenants
     * @param guildId            the required Discord server; an empty text removes it
     * @param requiredRole       the required Discord role; an empty text removes it
     * @param allowNewAccounts   whether people without an account get one
     * @param allowedDomains     the allowed email domains
     * @param requiredGroup      the required group; an empty text removes it
     * @param groupsClaim        the claim carrying the groups; an empty text returns to the default
     * @param removeOnLoss       whether people leave this provider's teams when they lose the group
     * @param administratorGroup the group whose members administer the server; an empty text removes it
     * @param providerLogout     whether signing out also signs out of the provider
     * @param checksSecondFactor whether the provider checks a second factor itself
     * @param secondFactorValues the {@code amr} or {@code acr} values that show a second factor; an empty list
     *                           returns to the defaults
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeSignInProvider", description = "Changes a sign-in provider. Absent values stay as they "
            + "are; for optional texts an empty text removes the value.")
    public record ChangeProvider(
            @Schema(description = "The version the change is based on.", example = "0") @Nullable Long version,
            @Schema(description = "The button text.", nullable = true) @Nullable String label,
            @Schema(description = "The button's icon.", nullable = true) @Nullable String icon,
            @Schema(description = "Whether people may sign in with it.", nullable = true) @Nullable Boolean enabled,
            @Schema(description = "The issuer, authority or base address; changing it reads the discovery document "
                    + "again.", nullable = true) @Nullable String issuer,
            @Schema(description = "The client id.", nullable = true) @Nullable String clientId,
            @Schema(description = "A new client secret; an empty text removes it (OpenID Connect only).",
                    nullable = true) @Nullable String clientSecret,
            @Schema(description = "Entra ID: the tenant.", nullable = true) @Nullable String tenant,
            @Schema(description = "Entra ID: the allowed tenant ids.", nullable = true)
            @Nullable List<String> allowedTenants,
            @Schema(description = "Discord: the required server; an empty text removes it.", nullable = true)
            @Nullable String guildId,
            @Schema(description = "Discord: the required role; an empty text removes it.", nullable = true)
            @Nullable String requiredRole,
            @Schema(description = "Whether people without an account get one at their first sign-in. Needs a "
                    + "condition: an email domain, a group, a Discord server, or Entra ID's tenants.",
                    nullable = true) @Nullable Boolean allowNewAccounts,
            @Schema(description = "The allowed email domains; an empty list allows any. Not for Entra ID, which does "
                    + "not verify addresses.", nullable = true) @Nullable List<String> allowedDomains,
            @Schema(description = "The required group; an empty text removes it.", nullable = true)
            @Nullable String requiredGroup,
            @Schema(description = "The claim carrying the groups; an empty text returns to the default.",
                    nullable = true) @Nullable String groupsClaim,
            @Schema(description = "Whether people leave this provider's teams when they lose the group.",
                    nullable = true) @Nullable Boolean removeOnLoss,
            @Schema(description = "The group whose members administer the server; an empty text removes it. "
                    + "Everyone the provider puts in it controls the server.", nullable = true)
            @Nullable String administratorGroup,
            @Schema(description = "Whether signing out of Parison also signs out of the provider.", nullable = true)
            @Nullable Boolean providerLogout,
            @Schema(description = "Whether the provider checks a second factor itself; not for Discord.",
                    nullable = true) @Nullable Boolean checksSecondFactor,
            @Schema(description = "The amr or acr values that show a second factor; an empty list returns to the "
                    + "defaults.", nullable = true) @Nullable List<String> secondFactorValues) {

        /**
         * Returns a description without the secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "ChangeProvider[version=" + this.version + "]";
        }
    }

    /**
     * Where to send the browser to start a sign-in at a provider.
     *
     * @param url the address; the shell navigates there
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "StartedProviderSignIn", description = "Where to send the browser; the shell navigates there.")
    public record Started(@Schema(description = "The address.") @NotNull String url) {
    }

    /**
     * Accepts an invitation with a provider.
     *
     * @param token    the invitation's token
     * @param provider the provider key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "JoinWithProvider", description = "Accepts an invitation by connecting a provider account.")
    public record Join(@Schema(description = "The invitation's token.") @Nullable String token,
                       @Schema(description = "The provider key.", example = "keycloak") @Nullable String provider) {

        /**
         * Returns a description without the token.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "Join[" + this.provider + "]";
        }
    }

    /**
     * Names a provider to connect, and the page to come back to.
     *
     * @param provider the provider key
     * @param returnTo the page of this server to come back to, such as {@code /account}, or {@code null} for
     *                 {@code /account}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProviderChoice", description = "Names a provider to connect, and the page to come back to.")
    public record Choice(@Schema(description = "The provider key.", example = "keycloak") @Nullable String provider,
                         @Schema(description = "The page of this server to come back to: a path with an optional "
                                 + "query that starts with a single slash and does not lead into /api. Absent: "
                                 + "/account.", nullable = true, example = "/account")
                         @Nullable String returnTo) {
    }

    /**
     * The page to come back to after confirming it is you through a provider.
     *
     * @param returnTo the page of this server, or {@code null} for {@code /account}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProviderReturn", description = "The page to come back to after confirming through a provider.")
    public record Return(@Schema(description = "The page of this server to come back to: a path with an optional "
            + "query that starts with a single slash and does not lead into /api. Absent: /account.",
            nullable = true, example = "/server/people") @Nullable String returnTo) {
    }

    /**
     * The verified address of a sign-in refused because an account here has it, for the person who signed in.
     *
     * @param email the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProviderMatchedAddress", description = "The verified address the provider sent, which an "
            + "account here already has.")
    public record MatchedAddress(@Schema(description = "The address.", example = "aiko@studio.example")
                                 @NotNull String email) {
    }

    /**
     * The result of an administrator's test sign-in.
     *
     * @param at            when it ended
     * @param testedBy      the display name of the administrator who tested
     * @param problem       the reason it was refused, or {@code null} if the provider's answer checked out
     * @param message       what went wrong, or {@code null}
     * @param issuer        the issuer that vouched, or {@code null}
     * @param subject       the provider's id of the person, or {@code null}
     * @param email         the address, or {@code null}
     * @param emailVerified whether the provider said the address is verified
     * @param name          the person's name, or {@code null}
     * @param username      the person's user name there, or {@code null}
     * @param groups        the groups the person is in
     * @param tenant        the Entra ID tenant, or {@code null}
     * @param member        whether the person is in the required Discord server
     * @param outcome       what a real sign-in would do, or {@code null}
     * @param account       the account it concerns, or {@code null}
     * @param unmet         the first unmet condition, or {@code null}
     * @param claims        every claim, each value as text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProviderTestResult", description = "What the last test sign-in of a provider received, kept "
            + "until the next test or until the provider is removed. It carries what the provider said about the "
            + "person, never a token.")
    public record TestResult(
            @Schema(description = "When it ended.") @NotNull Instant at,
            @Schema(description = "The display name of the administrator who tested.", example = "Erik")
            @NotNull String testedBy,
            @Schema(description = "Why it was refused; absent if the answer checked out.", nullable = true,
                    example = "failed") @Nullable String problem,
            @Schema(description = "What went wrong.", nullable = true) @Nullable String message,
            @Schema(description = "The issuer that vouched.", nullable = true) @Nullable String issuer,
            @Schema(description = "The provider's id of the person.", nullable = true) @Nullable String subject,
            @Schema(description = "The address.", nullable = true) @Nullable String email,
            @Schema(description = "Whether the provider said the address is verified. Entra ID never does.")
            boolean emailVerified,
            @Schema(description = "The person's name.", nullable = true) @Nullable String name,
            @Schema(description = "The person's user name there.", nullable = true) @Nullable String username,
            @Schema(description = "The groups (or Discord roles) the person is in.") @NotNull List<String> groups,
            @Schema(description = "Entra ID: the person's tenant.", nullable = true) @Nullable String tenant,
            @Schema(description = "Discord: whether the person is in the required server.") boolean member,
            @Schema(description = "What a real sign-in would do.", nullable = true, allowableValues = {"signs-in",
                    "creates-account", "link-existing", "unknown", "not-allowed", "disabled", "removed"})
            @Nullable String outcome,
            @Schema(description = "The account it concerns.", nullable = true) @Nullable String account,
            @Schema(description = "The first unmet condition.", nullable = true, allowableValues = {"domain", "group",
                    "server", "role"}) @Nullable String unmet,
            @Schema(description = "Every claim, each value as text.") @NotNull Map<String, String> claims) {
    }

    /**
     * The provider accounts the signed-in person connected, and the providers they may still connect.
     *
     * @param connected the connected accounts
     * @param available the turned-on providers not connected yet
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "OwnIdentities", description = "The provider accounts the signed-in person connected, and the "
            + "providers they may still connect.")
    public record Identities(@Schema(description = "The connected accounts, the oldest first.")
                             @NotNull List<Identity> connected,
                             @Schema(description = "The turned-on providers not connected yet, by label.")
                             @NotNull List<Available> available) {
    }

    /**
     * A connected provider account.
     *
     * @param provider     the provider key
     * @param label        the provider's button text
     * @param icon         the provider's icon
     * @param enabled      whether the provider is turned on
     * @param name         how the person is called there, or {@code null}
     * @param linkedAt     when it was connected
     * @param lastSignInAt when the person last signed in with it, or {@code null}
     * @param onlyWay      whether it is the only way the person signs in, so it cannot be disconnected
     * @param confirms     whether confirming who the person is through this provider counts: the provider is turned
     *                     on, is no Discord, and the person has no password, authenticator app or passkey to confirm
     *                     with instead
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "OwnIdentity", description = "A connected provider account.")
    public record Identity(
            @Schema(description = "The provider key.", example = "keycloak") @NotNull String provider,
            @Schema(description = "The provider's button text.") @NotNull String label,
            @Schema(description = "The provider's icon.") @NotNull String icon,
            @Schema(description = "Whether the provider is turned on.") boolean enabled,
            @Schema(description = "How the person is called there, such as an address.", nullable = true)
            @Nullable String name,
            @Schema(description = "When it was connected.") @NotNull Instant linkedAt,
            @Schema(description = "When the person last signed in with it.", nullable = true)
            @Nullable Instant lastSignInAt,
            @Schema(description = "Whether it is the only way the person signs in; it cannot be disconnected then.")
            boolean onlyWay,
            @Schema(description = "Whether confirming who the person is can go through this provider: it is turned "
                    + "on, it is no Discord, and the person has no password, authenticator app or passkey to "
                    + "confirm with instead.") boolean confirms) {
    }

    /**
     * A provider the person may connect.
     *
     * @param provider the provider key
     * @param label    the button text
     * @param icon     the icon
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "AvailableProvider", description = "A provider the person may connect.")
    public record Available(@Schema(description = "The provider key.") @NotNull String provider,
                            @Schema(description = "The button text.") @NotNull String label,
                            @Schema(description = "The icon.") @NotNull String icon) {
    }

    /**
     * What signing out still asks of the browser.
     *
     * @param providerLogoutUrl where to go to sign out of the provider too
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SignedOut", description = "The session is ended; the browser also signs out of its provider.")
    public record SignedOut(@Schema(description = "Where to go to sign out of the provider too.")
                            @NotNull String providerLogoutUrl) {
    }
}
