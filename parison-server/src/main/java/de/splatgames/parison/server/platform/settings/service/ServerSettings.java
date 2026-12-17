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

package de.splatgames.parison.server.platform.settings.service;

import de.splatgames.parison.server.common.security.SecretCipher;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.dto.ServerSettingsViews;
import de.splatgames.parison.server.platform.settings.persistence.ServerSettingEntity;
import de.splatgames.parison.server.platform.settings.persistence.ServerSettingRepository;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and changes the server settings with their types and rules.
 *
 * <h2>The settings</h2>
 * <ul>
 *   <li>{@link #publicUrl()}: the address people open the server at, such as {@code https://parison.example.com}.
 *       Links (invitations, resets) and passkeys depend on it. When it is {@code https}, cookies are only sent over
 *       TLS. It is an origin: {@code http} or {@code https}, a host and an optional port, nothing after it.</li>
 *   <li>{@link #email()}: the SMTP server that sends links. Without one, links are only shown to copy. Its password
 *       is stored sealed by {@link SecretCipher} and only {@link #emailPassword()} opens it.</li>
 *   <li>{@link #localLogin()}: who may sign in with a password.</li>
 *   <li>{@link #secondFactor()}: who must use a second factor, and the grace period to set one up.</li>
 *   <li>{@link #fileLimits()}: the most bytes of a file, and the most pixels, pixels per side and frames of an
 *       image.</li>
 * </ul>
 *
 * <p>Every change writes a {@link SecurityEventKind#SETTINGS_CHANGED} entry per setting, naming the setting and, for
 * a setting that is no secret, its new value. Only active administrators change settings through {@link #change};
 * the setup and the host commands use the dedicated methods.
 *
 * <p>The public address is read on every request that writes a cookie, so it is kept in memory and refreshed when
 * this service changes it; every other setting is read from the database each time, so a change made on the host is
 * seen at once. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ServerSettings {

    /**
     * The longest grace period, in hours: 30 days.
     */
    public static final long MAX_GRACE_HOURS = 720;

    /**
     * The grace period while none is set.
     */
    public static final Duration DEFAULT_GRACE = Duration.ofDays(2);

    /**
     * The name of the public address.
     */
    static final String PUBLIC_URL = "public-url";

    /**
     * The start of the names of the email server's settings.
     */
    static final String EMAIL = "smtp.";

    /**
     * The name of the local-login policy.
     */
    static final String LOCAL_LOGIN = "local-login";

    /**
     * The name of who must use a second factor.
     */
    static final String SECOND_FACTOR = "second-factor.required-for";

    /**
     * The name of the second-factor grace period.
     */
    static final String SECOND_FACTOR_GRACE = "second-factor.grace";

    /**
     * The start of the names of the file limits.
     */
    static final String FILES = "files.";

    /**
     * The name of the most bytes of one file.
     */
    static final String FILE_BYTES = FILES + "max-bytes";

    /**
     * The name of the most pixels of one image.
     */
    static final String IMAGE_PIXELS = FILES + "max-image-pixels";

    /**
     * The name of the most pixels of an image's side.
     */
    static final String IMAGE_SIDE = FILES + "max-image-side";

    /**
     * The name of the most frames of one image.
     */
    static final String IMAGE_FRAMES = FILES + "max-image-frames";

    /**
     * The start of the names of the agent settings.
     */
    static final String AGENTS = "agents.";

    /**
     * The name of whether people may connect agents.
     */
    static final String AGENTS_ENABLED = AGENTS + "enabled";

    /**
     * The name of whether connection keys may be issued and used.
     */
    static final String AGENT_KEYS = AGENTS + "keys";

    /**
     * The name of whether clients may register themselves.
     */
    static final String AGENT_REGISTRATION = AGENTS + "dynamic-registration";

    /**
     * The name of the addresses a self-registering client may return to, one per line.
     */
    static final String AGENT_REDIRECTS = AGENTS + "redirect-allowlist";

    /**
     * The name of the most calls of one connection per minute.
     */
    static final String AGENT_CALLS = AGENTS + "calls-per-minute";

    /**
     * The name of the most edits of one connection per hour.
     */
    static final String AGENT_WRITES = AGENTS + "writes-per-hour";

    /**
     * The name of the most characters of one tool result or resource read.
     */
    static final String AGENT_RESULT = AGENTS + "result-characters";

    /**
     * The name of how long a connection key works.
     */
    static final String AGENT_KEY_LIFETIME = AGENTS + "key-lifetime";

    /**
     * The name of after how long without a call a connection expires.
     */
    static final String AGENT_EXPIRY = AGENTS + "unused-expiry";

    /**
     * The purpose the email password is sealed for.
     */
    private static final String EMAIL_PASSWORD_PURPOSE = "setting:smtp.password";

    /**
     * A host name or an IP address in brackets or dotted form, as SMTP hosts are written.
     */
    private static final Pattern HOST = Pattern.compile("(?=.{1,253}$)[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?"
            + "(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*|\\[[0-9A-Fa-f:.]+]");

    /**
     * An email address, checked loosely: something, one {@code @}, a host.
     */
    private static final Pattern ADDRESS = Pattern.compile("[^@\\s<>\"]{1,64}@[A-Za-z0-9.-]{1,253}");

    /**
     * Stores the settings.
     */
    @NotNull
    private final ServerSettingRepository repository;

    /**
     * Seals and opens the email password.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * The public address as last read, or {@code null} before the first read.
     */
    @NotNull
    private final AtomicReference<Optional<URI>> publicUrl = new AtomicReference<>();

    /**
     * Creates the service.
     *
     * @param repository stores the settings
     * @param cipher     seals and opens the email password
     * @param events     writes the security log
     * @param clock      the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public ServerSettings(@NotNull final ServerSettingRepository repository,
                          @NotNull final SecretCipher cipher,
                          @NotNull final SecurityEvents events,
                          @NotNull final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the address people open the server at.
     *
     * @return the origin, such as {@code https://parison.example.com} without a trailing slash, or empty if it is not
     *         set
     */
    @NotNull
    public Optional<URI> publicUrl() {
        final Optional<URI> known = this.publicUrl.get();
        if (known != null) {
            return known;
        }
        final Optional<URI> read = this.repository.findById(PUBLIC_URL).map(row -> URI.create(row.value()));
        this.publicUrl.compareAndSet(null, read);
        return read;
    }

    /**
     * Tells whether the public address uses TLS, so cookies must only travel over TLS.
     *
     * @return {@code true} if the public address is set and starts with {@code https}
     */
    public boolean secure() {
        return this.publicUrl().map(url -> "https".equals(url.getScheme())).orElse(false);
    }

    /**
     * Returns the email server.
     *
     * @return the email server, or empty if none is set up
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<EmailServer> email() {
        final Map<String, String> values = this.repository.findByNameStartingWith(EMAIL).stream()
                .collect(Collectors.toMap(ServerSettingEntity::name, ServerSettingEntity::value));
        final String host = values.get(EMAIL + "host");
        if (host == null) {
            return Optional.empty();
        }
        return Optional.of(new EmailServer(host, Integer.parseInt(values.getOrDefault(EMAIL + "port", "587")),
                EmailSecurity.valueOf(values.getOrDefault(EMAIL + "security", "STARTTLS")),
                values.get(EMAIL + "username"), values.getOrDefault(EMAIL + "from", ""),
                values.containsKey(EMAIL + "password")));
    }

    /**
     * Returns the email server's password, opened; for the code that sends email only.
     *
     * @return the password, or empty if none is stored
     * @throws IllegalStateException if the stored password cannot be opened with the server's secret key
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<String> emailPassword() {
        return this.repository.findById(EMAIL + "password")
                .map(row -> this.cipher.open(EMAIL_PASSWORD_PURPOSE, row.value()));
    }

    /**
     * Returns who may sign in with a password.
     *
     * @return the policy; {@link LocalLoginPolicy#EVERYONE} while none is set
     */
    @NotNull
    @Transactional(readOnly = true)
    public LocalLoginPolicy localLogin() {
        return this.repository.findById(LOCAL_LOGIN).map(row -> LocalLoginPolicy.valueOf(row.value()))
                .orElse(LocalLoginPolicy.EVERYONE);
    }

    /**
     * Returns who must use a second factor.
     *
     * @return the policy; nobody, with a grace period of {@link #DEFAULT_GRACE}, while none is set
     */
    @NotNull
    @Transactional(readOnly = true)
    public SecondFactorPolicy secondFactor() {
        final SecondFactorRequirement requirement = this.repository.findById(SECOND_FACTOR)
                .map(row -> SecondFactorRequirement.valueOf(row.value())).orElse(SecondFactorRequirement.NOBODY);
        final Duration grace = this.repository.findById(SECOND_FACTOR_GRACE).map(row -> Duration.parse(row.value()))
                .orElse(DEFAULT_GRACE);
        return new SecondFactorPolicy(requirement, grace);
    }

    /**
     * Returns the limits every stored file and image is held to.
     *
     * @return the limits; {@link FileLimits#DEFAULTS} for each one that is not set
     */
    @NotNull
    @Transactional(readOnly = true)
    public FileLimits fileLimits() {
        final Map<String, String> values = this.repository.findByNameStartingWith(FILES).stream()
                .collect(Collectors.toMap(ServerSettingEntity::name, ServerSettingEntity::value));
        final FileLimits defaults = FileLimits.DEFAULTS;
        return new FileLimits(
                Optional.ofNullable(values.get(FILE_BYTES)).map(Long::parseLong).orElse(defaults.fileBytes()),
                Optional.ofNullable(values.get(IMAGE_PIXELS)).map(Long::parseLong).orElse(defaults.imagePixels()),
                Optional.ofNullable(values.get(IMAGE_SIDE)).map(Integer::parseInt).orElse(defaults.imageSide()),
                Optional.ofNullable(values.get(IMAGE_FRAMES)).map(Integer::parseInt)
                        .orElse(defaults.imageFrames()));
    }

    /**
     * Returns the installation's settings for agents.
     *
     * <p>The redirect allowlist is stored one address per line ({@code \n}); durations in the ISO-8601 form of
     * {@link Duration#parse(CharSequence)}.
     *
     * @return the settings; {@link AgentSettings#DEFAULTS} for each one that is not set
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentSettings agents() {
        final Map<String, String> values = this.repository.findByNameStartingWith(AGENTS).stream()
                .collect(Collectors.toMap(ServerSettingEntity::name, ServerSettingEntity::value));
        final AgentSettings defaults = AgentSettings.DEFAULTS;
        return new AgentSettings(
                Optional.ofNullable(values.get(AGENTS_ENABLED)).map(Boolean::parseBoolean)
                        .orElse(defaults.agentsEnabled()),
                Optional.ofNullable(values.get(AGENT_KEYS)).map(Boolean::parseBoolean)
                        .orElse(defaults.connectionKeysAllowed()),
                Optional.ofNullable(values.get(AGENT_REGISTRATION)).map(Boolean::parseBoolean)
                        .orElse(defaults.dynamicRegistration()),
                Optional.ofNullable(values.get(AGENT_REDIRECTS))
                        .map(text -> text.lines().filter(line -> !line.isBlank()).toList())
                        .orElse(defaults.redirectAllowlist()),
                Optional.ofNullable(values.get(AGENT_CALLS)).map(Integer::parseInt).orElse(defaults.callsPerMinute()),
                Optional.ofNullable(values.get(AGENT_WRITES)).map(Integer::parseInt).orElse(defaults.writesPerHour()),
                Optional.ofNullable(values.get(AGENT_RESULT)).map(Integer::parseInt)
                        .orElse(defaults.resultCharacters()),
                Optional.ofNullable(values.get(AGENT_KEY_LIFETIME)).map(Duration::parse)
                        .orElse(defaults.keyLifetime()),
                Optional.ofNullable(values.get(AGENT_EXPIRY)).map(Duration::parse).orElse(defaults.unusedExpiry()));
    }

    /**
     * Returns when the second-factor requirement was last set; a grace period never starts before it.
     *
     * @return the time, or empty while the requirement was never set
     * @since 0.1.0
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Instant> secondFactorChangedAt() {
        return this.repository.findById(SECOND_FACTOR).map(ServerSettingEntity::updatedAt);
    }

    /**
     * Describes the settings for the API, without any secret.
     *
     * @param viewer the user asking
     * @return the settings
     * @throws ApiException with status 403 if {@code viewer} is no active administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public ServerSettingsViews.Settings view(@NotNull final UserEntity viewer) {
        requireAdministrator(viewer);
        final SecondFactorPolicy secondFactor = this.secondFactor();
        final FileLimits files = this.fileLimits();
        return new ServerSettingsViews.Settings(this.publicUrl().map(URI::toString).orElse(null),
                this.email().map(email -> new ServerSettingsViews.Email(email.host(), email.port(),
                        email.security().name(), email.username(), email.from(), email.passwordSet())).orElse(null),
                this.localLogin().name(), new ServerSettingsViews.SecondFactor(secondFactor.requirement().name(),
                        secondFactor.gracePeriod().toHours()), new ServerSettingsViews.FileLimits(files.fileBytes(),
                        files.imagePixels(), files.imageSide(), files.imageFrames()));
    }

    /**
     * Changes settings; absent values stay as they are.
     *
     * <p>All values are checked before anything is stored, so a change with one invalid value changes nothing.
     *
     * @param actor  the administrator
     * @param change the change
     * @return the settings after the change
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public ServerSettingsViews.Settings change(@NotNull final UserEntity actor,
                                               @NotNull final ServerSettingsViews.Change change) {
        requireAdministrator(actor);
        final String url = change.publicUrl() == null || change.publicUrl().isBlank() ? null
                : normalizePublicUrl(change.publicUrl());
        final ServerSettingsViews.EmailChange email = change.email();
        final EmailServer server = email == null || email.host() == null || email.host().isBlank() ? null
                : checkEmail(email);
        final LocalLoginPolicy localLogin = change.localLogin() == null ? null
                : parse(LocalLoginPolicy.class, "local-login policy", change.localLogin());
        final ServerSettingsViews.SecondFactorChange factor = change.secondFactor();
        final SecondFactorRequirement requirement = factor == null || factor.requiredFor() == null ? null
                : parse(SecondFactorRequirement.class, "second-factor requirement", factor.requiredFor());
        final Long grace = factor == null ? null : factor.gracePeriodHours();
        if (grace != null && (grace < 0 || grace > MAX_GRACE_HOURS)) {
            throw ApiException.invalid("The grace period must be 0 to " + MAX_GRACE_HOURS + " hours");
        }
        final ServerSettingsViews.FileLimitsChange files = change.files();
        if (files != null) {
            checkFileLimits(files);
        }
        if (change.publicUrl() != null) {
            this.store(actor, PUBLIC_URL, url, url);
            this.publicUrl.set(Optional.ofNullable(url).map(URI::create));
        }
        if (email != null) {
            this.storeEmail(actor, server, email.password());
        }
        if (localLogin != null) {
            this.store(actor, LOCAL_LOGIN, localLogin.name(), localLogin.name());
        }
        if (requirement != null) {
            this.store(actor, SECOND_FACTOR, requirement.name(), requirement.name());
        }
        if (grace != null) {
            final String text = Duration.ofHours(grace).toString();
            this.store(actor, SECOND_FACTOR_GRACE, text, Long.toString(grace));
        }
        if (files != null) {
            this.storeLimit(actor, FILE_BYTES, files.maxFileBytes());
            this.storeLimit(actor, IMAGE_PIXELS, files.maxImagePixels());
            this.storeLimit(actor, IMAGE_SIDE, files.maxImageSide());
            this.storeLimit(actor, IMAGE_FRAMES, files.maxImageFrames());
        }
        return this.view(actor);
    }

    /**
     * Sets the public address while the first administrator is created; no administrator check, since the setup
     * checks itself.
     *
     * @param administrator the new administrator
     * @param url           the address, or {@code null} or blank to leave it unset
     * @throws ApiException with status 422 if the address breaks a rule
     */
    @Transactional
    public void setUpPublicUrl(@NotNull final UserEntity administrator, @Nullable final String url) {
        if (url == null || url.isBlank()) {
            return;
        }
        final String normalized = normalizePublicUrl(url);
        this.store(administrator, PUBLIC_URL, normalized, normalized);
        this.publicUrl.set(Optional.of(URI.create(normalized)));
    }

    /**
     * Sets who may sign in with a password, from a command on the host.
     *
     * @param policy the policy
     * @return {@code true} if the policy changed, {@code false} if it was already set
     */
    @Transactional
    public boolean changeLocalLoginFromHost(@NotNull final LocalLoginPolicy policy) {
        if (this.localLogin() == policy) {
            return false;
        }
        final ServerSettingEntity row = this.repository.findById(LOCAL_LOGIN).orElse(null);
        if (row == null) {
            this.repository.save(new ServerSettingEntity(LOCAL_LOGIN, policy.name(), this.clock.instant(), null));
        } else {
            row.change(policy.name(), this.clock.instant(), null);
        }
        this.events.event(SecurityEventKind.SETTINGS_CHANGED).via(SecurityEventVia.HOST).detail("setting", LOCAL_LOGIN)
                .detail("value", policy.name()).record();
        return true;
    }

    /**
     * Checks and normalizes a public address.
     *
     * @param text the address
     * @return the origin without a trailing slash, with scheme and host in lower case
     * @throws ApiException with status 422 if the text is no {@code http} or {@code https} origin
     */
    @NotNull
    public static String normalizePublicUrl(@NotNull final String text) {
        final String problem = "The public address must be http:// or https:// with a host and an optional port, "
                + "and nothing after it, such as https://parison.example.com";
        final URI uri;
        try {
            uri = new URI(text.strip());
        } catch (final URISyntaxException exception) {
            throw ApiException.invalid(problem);
        }
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        final String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null || !(path.isEmpty() || path.equals("/"))
                || text.length() > 255) {
            throw ApiException.invalid(problem);
        }
        return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() == -1 ? "" : ":"
                + uri.getPort());
    }

    /**
     * Checks the file limits of a change against their ranges.
     *
     * @param change the limits to store
     * @throws ApiException with status 422 if a limit is outside its range
     */
    private static void checkFileLimits(@NotNull final ServerSettingsViews.FileLimitsChange change) {
        try {
            if (change.maxFileBytes() != null) {
                FileLimits.check("file size", change.maxFileBytes(), FileLimits.MIN_FILE_BYTES,
                        FileLimits.MAX_FILE_BYTES);
            }
            if (change.maxImagePixels() != null) {
                FileLimits.check("image pixels", change.maxImagePixels(), FileLimits.MIN_IMAGE_PIXELS,
                        FileLimits.MAX_IMAGE_PIXELS);
            }
            if (change.maxImageSide() != null) {
                FileLimits.check("image side", change.maxImageSide(), FileLimits.MIN_IMAGE_SIDE,
                        FileLimits.MAX_IMAGE_SIDE);
            }
            if (change.maxImageFrames() != null) {
                FileLimits.check("image frames", change.maxImageFrames(), FileLimits.MIN_IMAGE_FRAMES,
                        FileLimits.MAX_IMAGE_FRAMES);
            }
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid(Objects.requireNonNull(exception.getMessage()));
        }
    }

    /**
     * Stores one file limit if the change sets it.
     *
     * @param actor the administrator
     * @param name  the setting's name
     * @param value the checked value, or {@code null} to keep the stored one
     */
    private void storeLimit(@NotNull final UserEntity actor, @NotNull final String name, @Nullable final Number value) {
        if (value != null) {
            this.store(actor, name, value.toString(), value.toString());
        }
    }

    /**
     * Checks an email server.
     *
     * @param change the email server to store
     * @return the checked server, with {@code passwordSet} as the change asks for
     * @throws ApiException with status 422 if a value breaks a rule
     */
    @NotNull
    private EmailServer checkEmail(@NotNull final ServerSettingsViews.EmailChange change) {
        final String host = Objects.requireNonNull(change.host()).strip();
        if (!HOST.matcher(host).matches()) {
            throw ApiException.invalid("The email server's host \"" + host + "\" is no host name");
        }
        final EmailSecurity security = change.security() == null ? EmailSecurity.STARTTLS
                : parse(EmailSecurity.class, "connection security", change.security());
        final int port = change.port() == null ? security.defaultPort() : change.port();
        if (port < 1 || port > 65_535) {
            throw ApiException.invalid("The port must be 1 to 65535");
        }
        final String username = change.username() == null || change.username().isBlank() ? null
                : change.username().strip();
        if (username != null && username.length() > 255) {
            throw ApiException.invalid("The email server's login name is longer than 255 characters");
        }
        final String from = change.from() == null ? "" : change.from().strip();
        if (!ADDRESS.matcher(from).matches()) {
            throw ApiException.invalid("The sender address \"" + from + "\" is no email address");
        }
        if (change.password() != null && change.password().length() > 1_000) {
            throw ApiException.invalid("The email server's password is longer than 1000 characters");
        }
        return new EmailServer(host, port, security, username, from, false);
    }

    /**
     * Stores or removes the email server.
     *
     * @param actor    the administrator
     * @param server   the checked server, or {@code null} to remove it
     * @param password the password: {@code null} keeps the stored one, unless the host, the port or the connection
     *                 security changes, which removes it; empty removes it
     */
    private void storeEmail(@NotNull final UserEntity actor,
                            @Nullable final EmailServer server,
                            @Nullable final String password) {
        if (server == null) {
            final boolean existed = !this.repository.findByNameStartingWith(EMAIL).isEmpty();
            this.repository.deleteAll(this.repository.findByNameStartingWith(EMAIL));
            if (existed) {
                this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(actor).detail("setting", "smtp")
                        .detail("value", "removed").record();
            }
            return;
        }
        final Optional<EmailServer> before = this.email();
        final boolean moved = before.isPresent() && (!before.get().host().equalsIgnoreCase(server.host())
                || before.get().port() != server.port() || before.get().security() != server.security());
        this.store(actor, EMAIL + "host", server.host(), server.host());
        this.store(actor, EMAIL + "port", Integer.toString(server.port()), Integer.toString(server.port()));
        this.store(actor, EMAIL + "security", server.security().name(), server.security().name());
        this.store(actor, EMAIL + "username", server.username(), server.username());
        this.store(actor, EMAIL + "from", server.from(), server.from());
        if (password != null) {
            this.store(actor, EMAIL + "password", password.isEmpty() ? null
                    : this.cipher.seal(EMAIL_PASSWORD_PURPOSE, password), password.isEmpty() ? "removed" : "changed");
        } else if (moved) {
            // The stored password belongs to the server it was given for; it never goes to another one.
            this.store(actor, EMAIL + "password", null, "removed");
        }
    }

    /**
     * Stores or removes one setting and records the change, if there is one.
     *
     * @param actor  who changes it
     * @param name   the setting's name
     * @param value  the new value, or {@code null} to remove it
     * @param logged what the security log says the new value is; never a secret
     */
    private void store(@NotNull final UserEntity actor,
                       @NotNull final String name,
                       @Nullable final String value,
                       @Nullable final String logged) {
        final ServerSettingEntity row = this.repository.findById(name).orElse(null);
        if (value == null) {
            if (row == null) {
                return;
            }
            this.repository.delete(row);
        } else if (row == null) {
            this.repository.save(new ServerSettingEntity(name, value, this.clock.instant(), actor.id()));
        } else if (row.value().equals(value)) {
            return;
        } else {
            row.change(value, this.clock.instant(), actor.id());
        }
        this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(actor).detail("setting", name)
                .detail("value", value == null ? "removed" : logged).record();
    }

    /**
     * Parses the name of an enum constant.
     *
     * @param <E>  the enum type
     * @param type the enum class
     * @param what what the value is, for the message
     * @param text the name
     * @return the constant
     * @throws ApiException with status 422 if no constant has that name
     */
    @NotNull
    private static <E extends Enum<E>> E parse(@NotNull final Class<E> type,
                                               @NotNull final String what,
                                               @NotNull final String text) {
        try {
            return Enum.valueOf(type, text);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("There is no " + what + " " + text);
        }
    }

    /**
     * Checks that a user may change the settings.
     *
     * @param actor the user
     * @throws ApiException with status 403 if the user is no active administrator
     */
    private static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only administrators change the server settings");
        }
    }

    /**
     * How the connection to the email server is protected.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum EmailSecurity {

        /**
         * TLS from the first byte, usually port 465.
         */
        TLS(465),

        /**
         * A plain connection upgraded with STARTTLS, usually port 587.
         */
        STARTTLS(587),

        /**
         * No protection, for a relay on the same host or network, usually port 25.
         */
        NONE(25);

        /**
         * The usual port.
         */
        private final int defaultPort;

        /**
         * Creates a constant.
         *
         * @param defaultPort the usual port
         */
        EmailSecurity(final int defaultPort) {
            this.defaultPort = defaultPort;
        }

        /**
         * Returns the usual port of this protection.
         *
         * @return the port
         */
        public int defaultPort() {
            return this.defaultPort;
        }
    }

    /**
     * The email server.
     *
     * @param host        the host name
     * @param port        the port
     * @param security    how the connection is protected
     * @param username    the login name, or {@code null} without login
     * @param from        the address emails come from
     * @param passwordSet whether a password is stored; {@link #emailPassword()} returns it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record EmailServer(@NotNull String host,
                              int port,
                              @NotNull EmailSecurity security,
                              @Nullable String username,
                              @NotNull String from,
                              boolean passwordSet) {
    }

    /**
     * Who must use a second factor.
     *
     * @param requirement who must
     * @param gracePeriod how long somebody newly required has to set one up
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SecondFactorPolicy(@NotNull SecondFactorRequirement requirement, @NotNull Duration gracePeriod) {
    }
}
