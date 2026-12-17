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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.net.URI;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The passkeys of accounts, through Spring Security's WebAuthn relying party and its JDBC repositories.
 *
 * <h2>Relying party</h2>
 * The relying party id is the host of the server's public address and the only allowed origin is that address, so
 * passkeys exist only once the public address is set ({@link #available()}). A relying party is made per address and
 * kept, so changing the address takes effect at once; passkeys made under another host no longer work, which is what
 * the browser would do anyway. Every ceremony asks for a discoverable credential and for user verification, so a
 * passkey alone is a complete sign-in (something the person has, unlocked by something they know or are).
 *
 * <h2>Ceremonies</h2>
 * Each ceremony is two calls: the options, which the caller keeps in the browser's session (they carry the challenge),
 * and the browser's answer, checked against them. Messages are the W3C JSON forms, read and written with Spring's
 * WebAuthn Jackson module. A failed check is answered with {@code 422} for a registration and {@code 401} for a
 * sign-in, with a sentence that reveals nothing about the stored credentials.
 *
 * <h2>Accounts</h2>
 * The WebAuthn user entity of an account is named by its username, which never changes, and is created on the first
 * registration; its random user handle is what the authenticator stores. Deleting the account deletes it and its
 * passkeys. The service writes no security log entry; its callers do. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Passkeys {

    /**
     * The name of the relying party, which some authenticators show.
     */
    public static final String RELYING_PARTY = "Parison";

    /**
     * The longest label of a passkey, in characters.
     */
    public static final int MAX_LABEL = 64;

    /**
     * Stores WebAuthn user entities.
     */
    @NotNull
    private final JdbcPublicKeyCredentialUserEntityRepository userEntities;

    /**
     * Stores passkeys.
     */
    @NotNull
    private final JdbcUserCredentialRepository credentials;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * The relying parties, one per public address used so far.
     */
    @NotNull
    private final Map<URI, Webauthn4JRelyingPartyOperations> parties = new ConcurrentHashMap<>();

    /**
     * Reads and writes the WebAuthn JSON forms.
     */
    @NotNull
    private final JsonMapper json = JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();

    /**
     * The type of a registration answer.
     */
    @NotNull
    private final JavaType attestation = this.json.getTypeFactory().constructParametricType(
            PublicKeyCredential.class, AuthenticatorAttestationResponse.class);

    /**
     * The type of a sign-in answer.
     */
    @NotNull
    private final JavaType assertion = this.json.getTypeFactory().constructParametricType(PublicKeyCredential.class,
            AuthenticatorAssertionResponse.class);

    /**
     * Creates the service.
     *
     * @param jdbc     runs the queries of the WebAuthn repositories, inside the current transaction
     * @param users    stores accounts
     * @param settings knows the public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public Passkeys(@NotNull final JdbcOperations jdbc,
                    @NotNull final UserRepository users,
                    @NotNull final ServerSettings settings) {
        Objects.requireNonNull(jdbc, "jdbc");
        this.userEntities = new JdbcPublicKeyCredentialUserEntityRepository(jdbc);
        this.credentials = new JdbcUserCredentialRepository(jdbc);
        this.users = Objects.requireNonNull(users, "users");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Tells whether passkeys can be used: the server's public address is set.
     *
     * @return {@code true} if they can
     */
    public boolean available() {
        return this.settings.publicUrl().isPresent();
    }

    /**
     * Returns the options for registering a new passkey for an account, creating its WebAuthn user entity first.
     *
     * @param user the account
     * @return the options; the caller keeps them for {@link #register(UserEntity, PublicKeyCredentialCreationOptions,
     *         JsonNode)}
     * @throws ApiException with status 409 if passkeys are not available
     */
    @NotNull
    @Transactional
    public PublicKeyCredentialCreationOptions creationOptions(@NotNull final UserEntity user) {
        final Webauthn4JRelyingPartyOperations party = this.party();
        final PublicKeyCredentialUserEntity existing = this.userEntities.findByUsername(user.username());
        if (existing == null) {
            this.userEntities.save(ImmutablePublicKeyCredentialUserEntity.builder().id(Bytes.random())
                    .name(user.username()).displayName(user.displayName()).build());
        } else if (!user.displayName().equals(existing.getDisplayName())) {
            this.userEntities.save(ImmutablePublicKeyCredentialUserEntity.builder().id(existing.getId())
                    .name(user.username()).displayName(user.displayName()).build());
        }
        return party.createPublicKeyCredentialCreationOptions(new ImmutablePublicKeyCredentialCreationOptionsRequest(
                UsernamePasswordAuthenticationToken.authenticated(user.username(), null, List.of())));
    }

    /**
     * Checks and stores a new passkey.
     *
     * @param user    the account the options were made for
     * @param options the options of the ceremony
     * @param body    the browser's answer: {@code {"label": ..., "credential": {...}}}
     * @return the stored passkey
     * @throws ApiException with status 409 if passkeys are not available or the options belong to another account,
     *                      422 if the answer does not check out
     */
    @NotNull
    @Transactional
    public Passkey register(@NotNull final UserEntity user,
                            @NotNull final PublicKeyCredentialCreationOptions options,
                            @NotNull final JsonNode body) {
        final Webauthn4JRelyingPartyOperations party = this.party();
        if (!user.username().equals(options.getUser().getName())) {
            throw ApiException.conflict("This passkey was started for another account; start again");
        }
        final String label = label(body.path("label").isString() ? body.path("label").stringValue() : null);
        final RelyingPartyPublicKey key;
        try {
            key = new RelyingPartyPublicKey(this.json.treeToValue(body.path("credential"), this.attestation),
                    label);
        } catch (final JacksonException | IllegalArgumentException | NullPointerException exception) {
            throw ApiException.invalid("The browser's answer is not a passkey");
        }
        final CredentialRecord stored;
        try {
            stored = party.registerCredential(new ImmutableRelyingPartyRegistrationRequest(options, key));
        } catch (final RuntimeException exception) {
            throw ApiException.invalid("The passkey could not be checked; try again, or use another passkey");
        }
        return view(stored);
    }

    /**
     * Returns the options for signing in with a passkey.
     *
     * @param user the account whose passkeys may answer, or {@code null} for any passkey (usernameless)
     * @return the options; the caller keeps them for {@link #authenticate(PublicKeyCredentialRequestOptions, JsonNode)}
     * @throws ApiException with status 409 if passkeys are not available
     */
    @NotNull
    @Transactional(readOnly = true)
    public PublicKeyCredentialRequestOptions requestOptions(@Nullable final UserEntity user) {
        return this.party().createCredentialRequestOptions(new ImmutablePublicKeyCredentialRequestOptionsRequest(
                user == null ? null : UsernamePasswordAuthenticationToken.authenticated(user.username(), null,
                        List.of())));
    }

    /**
     * Checks a passkey's answer to a sign-in and records its use.
     *
     * @param options the options of the ceremony
     * @param body    the browser's answer, a {@code PublicKeyCredential} in JSON
     * @return the account the passkey belongs to
     * @throws ApiException with status 401 if the answer does not check out or names no account
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public UserEntity authenticate(@NotNull final PublicKeyCredentialRequestOptions options,
                                   @NotNull final JsonNode body) {
        final Webauthn4JRelyingPartyOperations party = this.party();
        final PublicKeyCredential<AuthenticatorAssertionResponse> credential;
        try {
            credential = this.json.treeToValue(body, this.assertion);
        } catch (final JacksonException | IllegalArgumentException | NullPointerException exception) {
            throw ApiException.unauthorized("The browser's answer is not a passkey");
        }
        final PublicKeyCredentialUserEntity owner;
        try {
            owner = party.authenticate(new RelyingPartyAuthenticationRequest(options, credential));
        } catch (final RuntimeException exception) {
            throw ApiException.unauthorized("This passkey is not known here, or it could not be checked");
        }
        return this.users.findByUsername(owner.getName())
                .orElseThrow(() -> ApiException.unauthorized("This passkey is not known here"));
    }

    /**
     * Returns the passkeys of an account.
     *
     * @param user the account
     * @return the passkeys, the oldest first
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<Passkey> list(@NotNull final UserEntity user) {
        return this.records(user).stream().map(Passkeys::view)
                .sorted(Comparator.comparing(Passkey::createdAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Tells how many passkeys an account has.
     *
     * @param user the account
     * @return the number
     */
    @Transactional(readOnly = true)
    public int count(@NotNull final UserEntity user) {
        return this.records(user).size();
    }

    /**
     * Renames a passkey of an account.
     *
     * @param user  the account
     * @param id    the passkey's credential id in base64url
     * @param label the new label
     * @return the renamed passkey
     * @throws ApiException with status 404 if the account has no such passkey, 422 if the label is too long
     */
    @NotNull
    @Transactional
    public Passkey rename(@NotNull final UserEntity user, @NotNull final String id, @Nullable final String label) {
        final CredentialRecord record = this.find(user, id);
        final CredentialRecord renamed = ImmutableCredentialRecord.fromCredentialRecord(record).label(label(label))
                .build();
        this.credentials.save(renamed);
        return view(renamed);
    }

    /**
     * Returns a passkey of an account.
     *
     * @param user the account
     * @param id   the passkey's credential id in base64url
     * @return the passkey
     * @throws ApiException with status 404 if the account has no such passkey
     */
    @NotNull
    @Transactional(readOnly = true)
    public Passkey get(@NotNull final UserEntity user, @NotNull final String id) {
        return view(this.find(user, id));
    }

    /**
     * Removes a passkey of an account.
     *
     * @param user the account
     * @param id   the passkey's credential id in base64url
     * @return the removed passkey
     * @throws ApiException with status 404 if the account has no such passkey
     */
    @NotNull
    @Transactional
    public Passkey remove(@NotNull final UserEntity user, @NotNull final String id) {
        final CredentialRecord record = this.find(user, id);
        this.credentials.delete(record.getCredentialId());
        return view(record);
    }

    /**
     * Removes every passkey of an account.
     *
     * @param user the account
     * @return how many were removed
     */
    @Transactional
    public int clear(@NotNull final UserEntity user) {
        final PublicKeyCredentialUserEntity entity = this.userEntities.findByUsername(user.username());
        if (entity == null) {
            return 0;
        }
        final int count = this.credentials.findByUserId(entity.getId()).size();
        this.userEntities.delete(entity.getId());
        return count;
    }

    /**
     * Writes a WebAuthn object in its W3C JSON form.
     *
     * @param value the options
     * @return the JSON tree
     */
    @NotNull
    public JsonNode toJson(@NotNull final Object value) {
        return this.json.valueToTree(value);
    }

    /**
     * Reads a request body as a JSON tree.
     *
     * @param body the body
     * @return the tree
     * @throws ApiException with status 400 if the body is no JSON
     */
    @NotNull
    public JsonNode read(@NotNull final String body) {
        try {
            return this.json.readTree(body);
        } catch (final JacksonException exception) {
            throw ApiException.invalid("The request is not JSON");
        }
    }

    /**
     * Returns the relying party of the current public address.
     *
     * @return the relying party
     * @throws ApiException with status 409 if no public address is set
     */
    @NotNull
    private Webauthn4JRelyingPartyOperations party() {
        final URI url = this.settings.publicUrl().orElseThrow(() -> ApiException.conflict("Passkeys need the "
                + "server's public address; an administrator sets it in the server settings"));
        return this.parties.computeIfAbsent(url, this::newParty);
    }

    /**
     * Makes the relying party of a public address.
     *
     * @param url the public address
     * @return the relying party
     */
    @NotNull
    private Webauthn4JRelyingPartyOperations newParty(@NotNull final URI url) {
        final String origin = url.toString().endsWith("/") ? url.toString().substring(0, url.toString().length() - 1)
                : url.toString();
        final Webauthn4JRelyingPartyOperations party = new Webauthn4JRelyingPartyOperations(this.userEntities,
                this.credentials, PublicKeyCredentialRpEntity.builder().id(url.getHost()).name(RELYING_PARTY).build(),
                Set.of(origin));
        party.setCustomizeCreationOptions(options -> options.authenticatorSelection(AuthenticatorSelectionCriteria
                .builder().residentKey(ResidentKeyRequirement.REQUIRED)
                .userVerification(UserVerificationRequirement.REQUIRED).build()));
        party.setCustomizeRequestOptions(options -> options.userVerification(UserVerificationRequirement.REQUIRED));
        return party;
    }

    /**
     * Returns the stored passkeys of an account.
     *
     * @param user the account
     * @return the records, empty if it has none
     */
    @NotNull
    private List<CredentialRecord> records(@NotNull final UserEntity user) {
        final PublicKeyCredentialUserEntity entity = this.userEntities.findByUsername(user.username());
        return entity == null ? List.of() : this.credentials.findByUserId(entity.getId());
    }

    /**
     * Finds a passkey of an account.
     *
     * @param user the account
     * @param id   the credential id in base64url
     * @return the record
     * @throws ApiException with status 404 if the account has no such passkey
     */
    @NotNull
    private CredentialRecord find(@NotNull final UserEntity user, @NotNull final String id) {
        return this.records(user).stream().filter(record -> record.getCredentialId().toBase64UrlString().equals(id))
                .findFirst().orElseThrow(() -> ApiException.notFound("You have no such passkey; it may have been "
                        + "removed already"));
    }

    /**
     * Checks a label, using a plain name when none is given.
     *
     * @param label the label, or {@code null}
     * @return the stripped label
     * @throws ApiException with status 422 if it is too long
     */
    @NotNull
    private static String label(@Nullable final String label) {
        final String text = label == null || label.isBlank() ? "Passkey" : label.strip();
        if (text.codePointCount(0, text.length()) > MAX_LABEL) {
            throw ApiException.invalid("A passkey's name has at most " + MAX_LABEL + " characters");
        }
        return text;
    }

    /**
     * Describes a stored passkey.
     *
     * @param record the record
     * @return the passkey
     */
    @NotNull
    private static Passkey view(@NotNull final CredentialRecord record) {
        return new Passkey(record.getCredentialId().toBase64UrlString(), record.getLabel(), record.getCreated(),
                record.getLastUsed());
    }

    /**
     * A passkey of an account.
     *
     * @param id         the credential id in base64url
     * @param label      the name the person gave it
     * @param createdAt  when it was added, or {@code null} if unknown
     * @param lastUsedAt when it was last used to sign in, or {@code null} if never
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Passkey(@NotNull String id,
                          @NotNull String label,
                          @Nullable Instant createdAt,
                          @Nullable Instant lastUsedAt) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException if {@code id} or {@code label} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Passkey {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
        }
    }
}
