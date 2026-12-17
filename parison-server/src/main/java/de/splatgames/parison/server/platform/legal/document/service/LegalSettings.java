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
package de.splatgames.parison.server.platform.legal.document.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries;
import de.splatgames.parison.server.platform.settings.persistence.ServerSettingEntity;
import de.splatgames.parison.server.platform.settings.persistence.ServerSettingRepository;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The settings of the legal area: whether API tokens and agents are gated too, the operator's own security contact
 * and the fallback language of the documents. Each is a row of the server settings, absent until changed.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LegalSettings {

    /**
     * The setting that gates API tokens and agents too.
     */
    @NotNull
    static final String GATE_TOKENS = "legal.gate-tokens";

    /**
     * The setting with the operator's security contact.
     */
    @NotNull
    static final String SECURITY_CONTACT = "legal.security-contact";

    /**
     * The setting with the fallback language.
     */
    @NotNull
    static final String FALLBACK_LANGUAGE = "legal.fallback-language";

    /**
     * The fallback language while none is set.
     */
    @NotNull
    public static final String DEFAULT_LANGUAGE = "en";

    /**
     * A language tag as the documents accept it.
     */
    @NotNull
    public static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}(-[A-Za-z0-9]{2,4})?");

    /**
     * An email address, checked loosely.
     */
    @NotNull
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]{1,190}\\.[^@\\s.]{2,}");

    /**
     * An https address without white space.
     */
    @NotNull
    private static final Pattern HTTPS = Pattern.compile("https://[^\\s]{3,250}");

    /**
     * The settings rows.
     */
    @NotNull
    private final ServerSettingRepository repository;

    /**
     * The second-factor check for sensitive changes.
     */
    @NotNull
    private final SecondFactors secondFactors;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents securityEvents;

    /**
     * Tells listeners that the settings changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * The clock of the change times.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the settings.
     *
     * @param repository     the settings rows
     * @param secondFactors  the second-factor check for sensitive changes
     * @param securityEvents the security log
     * @param events         tells listeners that the settings changed
     * @param clock          the clock of the change times
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalSettings(@NotNull final ServerSettingRepository repository,
                         @NotNull final SecondFactors secondFactors,
                         @NotNull final SecurityEvents securityEvents,
                         @NotNull final ApplicationEventPublisher events,
                         @NotNull final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.secondFactors = Objects.requireNonNull(secondFactors, "secondFactors");
        this.securityEvents = Objects.requireNonNull(securityEvents, "securityEvents");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells whether API tokens and agents are refused too while their person must agree.
     *
     * @return {@code true} if the operator switched that on
     */
    @Transactional(readOnly = true)
    public boolean gateTokens() {
        return this.repository.findById(GATE_TOKENS).map(row -> Boolean.parseBoolean(row.value())).orElse(false);
    }

    /**
     * Returns the operator's own security contact.
     *
     * @return the contact, or empty
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<String> securityContact() {
        return this.repository.findById(SECURITY_CONTACT).map(ServerSettingEntity::value);
    }

    /**
     * Returns the fallback language of the documents.
     *
     * @return the language, {@code en} unless changed
     */
    @NotNull
    @Transactional(readOnly = true)
    public String fallbackLanguage() {
        return this.repository.findById(FALLBACK_LANGUAGE).map(ServerSettingEntity::value).orElse(DEFAULT_LANGUAGE);
    }

    /**
     * Returns all settings of the legal area to an administrator.
     *
     * @param viewer the person asking
     * @return the settings
     * @throws ApiException with status 403 unless {@code viewer} is an active administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public LegalDocumentViews.Settings view(@NotNull final UserEntity viewer) {
        LegalDocuments.requireAdministrator(viewer);
        return new LegalDocumentViews.Settings(this.gateTokens(), this.securityContact().orElse(null),
                this.fallbackLanguage());
    }

    /**
     * Changes settings of the legal area. A sensitive change: the administrator confirms who they are first. Every
     * setting that changes is in the security log.
     *
     * @param actor  the administrator
     * @param change the change; absent values stay
     * @return the settings after the change
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, or with status 422 if a
     *                      value breaks a rule
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.Settings change(@NotNull final UserEntity actor,
                                              @NotNull final LegalDocumentViews.SettingsChange change) {
        LegalDocuments.requireAdministrator(actor);
        this.secondFactors.requireSensitiveAdministration();
        if (change.gateTokens() != null) {
            this.store(actor, GATE_TOKENS, change.gateTokens() ? "true" : null);
        }
        if (change.securityContact() != null) {
            final String contact = change.securityContact().strip();
            if (!contact.isEmpty() && (!LegalDocumentQueries.storable(contact)
                    || (!EMAIL.matcher(contact).matches() && !HTTPS.matcher(contact).matches()))) {
                throw ApiException.invalid("The security contact is an email address or an https address");
            }
            this.store(actor, SECURITY_CONTACT, contact.isEmpty() ? null : contact);
        }
        if (change.fallbackLanguage() != null) {
            final String language = change.fallbackLanguage().strip().toLowerCase(Locale.ROOT);
            if (!LANGUAGE.matcher(language).matches()) {
                throw ApiException.invalid("The fallback language is a language tag such as en or de");
            }
            this.store(actor, FALLBACK_LANGUAGE, DEFAULT_LANGUAGE.equals(language) ? null : language);
        }
        this.events.publishEvent(new LegalChanged());
        return this.view(actor);
    }

    /**
     * Stores one setting and logs it, unless it has the value already.
     *
     * @param actor the administrator
     * @param name  the setting
     * @param value the value, or {@code null} to remove it
     */
    private void store(@NotNull final UserEntity actor, @NotNull final String name, @Nullable final String value) {
        final ServerSettingEntity row = this.repository.findById(name).orElse(null);
        if (Objects.equals(row == null ? null : row.value(), value)) {
            return;
        }
        if (value == null) {
            this.repository.delete(row);
        } else if (row == null) {
            this.repository.save(new ServerSettingEntity(name, value, this.clock.instant(), actor.id()));
        } else {
            row.change(value, this.clock.instant(), actor.id());
        }
        this.securityEvents.event(SecurityEventKind.SETTINGS_CHANGED).actor(actor).detail("setting", name)
                .detail("value", value == null ? "removed" : value).record();
    }
}
