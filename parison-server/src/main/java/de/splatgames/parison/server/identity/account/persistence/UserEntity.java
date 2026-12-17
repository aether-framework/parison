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

package de.splatgames.parison.server.identity.account.persistence;

import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.AccountState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A stored user account: the table {@code app_user}.
 *
 * <p>The entity is mutable and confined to the transaction that loaded it; the account services are the only code
 * that changes it. The password is stored as a hash in Spring Security's {@code {id}...} form, never in clear text.
 * An account has no password while it is {@linkplain AccountState#INVITED invited}, and none when its person signs in
 * only through a provider.
 *
 * <p>{@link #active()} is the question most code asks: only an active account signs in, uses tokens and acts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UserRepository
 * @see AccountService
 */
@Entity
@Table(name = "app_user")
public class UserEntity {

    /**
     * The user id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The login name, lower case.
     */
    @Column(name = "username", nullable = false, length = 32)
    @Nullable
    private String username;

    /**
     * The name other users see.
     */
    @Column(name = "display_name", nullable = false, length = 100)
    @Nullable
    private String displayName;

    /**
     * The hash of the password in Spring Security's {@code {id}...} form, or {@code null} if the account has none.
     */
    @Column(name = "password_hash", length = 255)
    @Nullable
    private String passwordHash;

    /**
     * Whether the user administers the server.
     */
    @Column(name = "administrator", nullable = false)
    private boolean administrator;

    /**
     * The key of the sign-in provider whose administrator group granted the administration, or {@code null} when it
     * was granted here (or there is none).
     */
    @Column(name = "administrator_provider", length = 64)
    @Nullable
    private String administratorProvider;

    /**
     * Whether the account is invited, active or disabled.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    @Nullable
    private AccountState state;

    /**
     * The account's id in a directory that provisions accounts, or {@code null}.
     */
    @Column(name = "external_id", length = 255)
    @Nullable
    private String externalId;

    /**
     * The address emails to the person go to, in lower case; {@code null} without one.
     */
    @Column(name = "email", length = 254)
    @Nullable
    private String email;

    /**
     * When the person last signed in, or {@code null} if never; written by
     * {@link UserRepository#recordSignIn}, which leaves the version alone.
     */
    @Column(name = "last_sign_in_at", insertable = false, updatable = false)
    @Nullable
    private Instant lastSignInAt;

    /**
     * When the person was first welcomed on the server, or {@code null} if not yet; written by
     * {@link UserRepository#welcome}, which leaves the version alone.
     */
    @Column(name = "first_welcomed_at", insertable = false, updatable = false)
    @Nullable
    private Instant firstWelcomedAt;

    /**
     * When the account was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * The optimistic lock version, raised by every saved change.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected UserEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates an account: {@linkplain AccountState#ACTIVE active} with a password, {@linkplain AccountState#INVITED
     * invited} without one.
     *
     * @param id            the user id
     * @param username      the login name, already checked and lower case
     * @param displayName   the name other users see
     * @param passwordHash  the encoded password, or {@code null} for an invited account
     * @param administrator whether the user administers the server
     * @param now           the creation time
     * @throws NullPointerException if {@code id}, {@code username}, {@code displayName} or {@code now} is
     *                              {@code null}
     */
    public UserEntity(@NotNull final UUID id,
                      @NotNull final String username,
                      @NotNull final String displayName,
                      @Nullable final String passwordHash,
                      final boolean administrator,
                      @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.username = Objects.requireNonNull(username, "username");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.passwordHash = passwordHash;
        this.administrator = administrator;
        this.state = passwordHash == null ? AccountState.INVITED : AccountState.ACTIVE;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Returns the user id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the login name.
     *
     * @return the username, lower case
     */
    @NotNull
    public String username() {
        return Objects.requireNonNull(this.username, "username");
    }

    /**
     * Returns the name other users see.
     *
     * @return the display name
     */
    @NotNull
    public String displayName() {
        return Objects.requireNonNull(this.displayName, "displayName");
    }

    /**
     * Returns the encoded password.
     *
     * @return the password hash, or {@code null} if the account has no password
     */
    @Nullable
    public String passwordHash() {
        return this.passwordHash;
    }

    /**
     * Tells whether the user administers the server.
     *
     * <p>An administrator whose account is not {@linkplain #active() active} administers nothing.
     *
     * @return {@code true} for administrators
     */
    public boolean administrator() {
        return this.administrator;
    }

    /**
     * Returns whether the account is invited, active or disabled.
     *
     * @return the state
     */
    @NotNull
    public AccountState state() {
        return Objects.requireNonNull(this.state, "state");
    }

    /**
     * Tells whether the account is active, the only state in which its person signs in, uses tokens and acts.
     *
     * @return {@code true} for an active account
     */
    public boolean active() {
        return this.state == AccountState.ACTIVE;
    }

    /**
     * Returns the account's id in a directory that provisions accounts.
     *
     * @return the external id, or {@code null} if the account has none
     */
    @Nullable
    public String externalId() {
        return this.externalId;
    }

    /**
     * Returns when the person last signed in.
     *
     * @return the time, or {@code null} if never
     */
    @Nullable
    public Instant lastSignInAt() {
        return this.lastSignInAt;
    }

    /**
     * Returns when the person was first welcomed on the server.
     *
     * @return the time, or {@code null} if not yet
     */
    @Nullable
    public Instant firstWelcomedAt() {
        return this.firstWelcomedAt;
    }

    /**
     * Returns when the account was created.
     *
     * @return the creation time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns the optimistic lock version.
     *
     * @return the version, starting at 0
     */
    public long version() {
        return this.version;
    }

    /**
     * Changes the display name.
     *
     * @param newDisplayName the new display name
     */
    public void changeDisplayName(@NotNull final String newDisplayName) {
        this.displayName = newDisplayName;
    }

    /**
     * Replaces the encoded password.
     *
     * @param newPasswordHash the new encoded password, or {@code null} to remove the password
     */
    public void changePassword(@Nullable final String newPasswordHash) {
        this.passwordHash = newPasswordHash;
    }

    /**
     * Grants or revokes server administration here; an administration granted here belongs to no provider.
     *
     * @param newAdministrator whether the user administers the server
     */
    public void changeAdministrator(final boolean newAdministrator) {
        this.administrator = newAdministrator;
        this.administratorProvider = null;
    }

    /**
     * Grants server administration through a sign-in provider's administrator group, which may take it back when
     * the person leaves the group.
     *
     * @param provider the provider key
     */
    public void grantAdministrationThrough(@NotNull final String provider) {
        this.administrator = true;
        this.administratorProvider = provider;
    }

    /**
     * Returns the sign-in provider whose group granted the administration.
     *
     * @return the provider key, or {@code null} if it was granted here or there is none
     */
    @Nullable
    public String administratorProvider() {
        return this.administratorProvider;
    }

    /**
     * Changes the state; {@link AccountService} decides which changes are allowed.
     *
     * @param newState the new state
     * @throws NullPointerException if {@code newState} is {@code null}
     */
    public void changeState(@NotNull final AccountState newState) {
        this.state = Objects.requireNonNull(newState, "newState");
    }

    /**
     * Returns the address emails to the person go to.
     *
     * @return the address in lower case, or {@code null} if the account has none
     */
    @Nullable
    public String email() {
        return this.email;
    }

    /**
     * Replaces the address emails to the person go to.
     *
     * @param newEmail the checked address in lower case, or {@code null} for none
     */
    public void changeEmail(@Nullable final String newEmail) {
        this.email = newEmail;
    }

    /**
     * Sets or removes the external id.
     *
     * @param newExternalId the external id, or {@code null} to remove it
     */
    public void changeExternalId(@Nullable final String newExternalId) {
        this.externalId = newExternalId;
    }
}
