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
package de.splatgames.parison.server.platform.legal.agreement.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.legal.agreement.dto.AgreementViews;
import de.splatgames.parison.server.platform.legal.agreement.persistence.LegalAgreementQueries;
import de.splatgames.parison.server.platform.legal.agreement.persistence.LegalAgreementQueries.AgreedRow;
import de.splatgames.parison.server.platform.legal.agreement.persistence.LegalAgreementQueries.PendingRow;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries.DocumentRow;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries.TextRow;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries.VersionRow;
import de.splatgames.parison.server.platform.legal.document.service.LegalDocuments;
import de.splatgames.parison.server.platform.legal.document.service.LegalSettings;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Agreements to the operator's legal documents: what a person still has to agree to, agreeing, and who agreed.
 *
 * <p>An agreement is recorded only for the document's current version and only with the hash of one of that
 * version's texts, the text the person was shown. A request that names an older version or a hash the current
 * version does not have records nothing and answers status 409 with the problem type {@code legal-stale}; the
 * person reads the new text and agrees again. Agreeing locks the document rows in slug order, as publishing does, so
 * a publish and an agreement to the same document take turns. Several versions are agreed to together or not at
 * all, and agreeing twice to the same version records it once.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LegalAgreements {

    /**
     * The agreements.
     */
    @NotNull
    private final LegalAgreementQueries agreements;

    /**
     * The documents.
     */
    @NotNull
    private final LegalDocumentQueries documents;

    /**
     * The legal settings, for the fallback language.
     */
    @NotNull
    private final LegalSettings settings;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents securityEvents;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param agreements     the agreements
     * @param documents      the documents
     * @param settings       the legal settings, for the fallback language
     * @param securityEvents the security log
     * @param clock          the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalAgreements(@NotNull final LegalAgreementQueries agreements,
                           @NotNull final LegalDocumentQueries documents,
                           @NotNull final LegalSettings settings,
                           @NotNull final SecurityEvents securityEvents,
                           @NotNull final Clock clock) {
        this.agreements = Objects.requireNonNull(agreements, "agreements");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.securityEvents = Objects.requireNonNull(securityEvents, "securityEvents");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the current versions a person still has to agree to, with the text to show.
     *
     * @param person   the person
     * @param language the language to show, if the version has it
     * @return the versions, in the order of the documents
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<AgreementViews.Pending> pending(@NotNull final UserEntity person, @NotNull final String language) {
        final String fallback = this.settings.fallbackLanguage();
        final List<AgreementViews.Pending> result = new ArrayList<>();
        for (final PendingRow row : this.agreements.pending(person.id())) {
            final List<TextRow> texts = this.documents.texts(row.versionId());
            if (texts.isEmpty()) {
                continue;
            }
            final TextRow text = LegalDocuments.choose(texts, language, fallback);
            result.add(new AgreementViews.Pending(row.slug(), row.kind(), row.label(), text.title(),
                    text.language(), text.summary(), row.changeNote(), text.body(), text.sha256(),
                    row.effectiveAt(), !row.agreedBefore()));
        }
        return List.copyOf(result);
    }

    /**
     * Returns every agreement a person gave.
     *
     * @param person the person
     * @return the agreements
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgreementViews.Mine mine(@NotNull final UserEntity person) {
        return new AgreementViews.Mine(this.agreements.mine(person.id()).stream()
                .map(row -> new AgreementViews.Agreement(row.slug(), row.label(), row.language(), row.sha256(),
                        row.acceptedAt(), row.valid()))
                .toList());
    }

    /**
     * Records agreements, all or none. Only a person's browser session agrees: an agreement is a statement of the
     * person, which neither an API token nor an agent can make for them.
     *
     * <p>The account stays locked until the agreements are recorded. One deleted after the request found it is
     * answered like any request of an account that is gone.
     *
     * @param person the person agreeing
     * @param accept the versions with the hash of the text shown
     * @return every agreement of the person afterwards
     * @throws ApiException with status 401 if the account was deleted or disabled meanwhile, 403 unless the request
     *                      comes from a browser session of an active account, 422 if the request names no version or
     *                      misses a value, 404 if a document is missing, or 409 with the problem type
     *                      {@code legal-stale} and the property {@code current} if a named version is not current or
     *                      the hash is not one of its texts
     */
    @NotNull
    @Transactional
    public AgreementViews.Mine accept(@NotNull final UserEntity person, @NotNull final AgreementViews.Accept accept) {
        final LegalGate.Channel channel = LegalGate.channel(SecurityContextHolder.getContext().getAuthentication());
        if (channel != LegalGate.Channel.SESSION) {
            throw ApiException.forbidden("Only the person agrees to the legal documents, signed in in a browser; an "
                    + "API token or an agent cannot agree for them");
        }
        if (!person.active()) {
            throw ApiException.forbidden("Only an active account agrees to the legal documents");
        }
        if (accept.versions() == null || accept.versions().isEmpty()) {
            throw ApiException.invalid("Name at least one version to agree to");
        }
        final Map<String, AgreementViews.AcceptVersion> bySlug = new LinkedHashMap<>();
        for (final AgreementViews.AcceptVersion version : accept.versions()) {
            if (version == null || version.slug() == null || version.label() == null || version.sha256() == null) {
                throw ApiException.invalid("Every version names slug, label and sha256");
            }
            if (bySlug.put(version.slug(), version) != null) {
                throw ApiException.invalid("The document " + version.slug() + " is named twice");
            }
        }
        final List<AgreementViews.Current> stale = new ArrayList<>();
        final List<Prepared> prepared = new ArrayList<>();
        for (final String slug : bySlug.keySet().stream().sorted().toList()) {
            final AgreementViews.AcceptVersion asked = bySlug.get(slug);
            final DocumentRow document = this.documents.lockDocument(slug)
                    .orElseThrow(() -> ApiException.notFound("There is no legal document " + slug));
            final Optional<VersionRow> current = Optional.ofNullable(document.currentVersionId())
                    .flatMap(this.documents::version);
            if (current.isEmpty()) {
                throw ApiException.notFound("The legal document " + slug + " has no current version");
            }
            final VersionRow version = current.get();
            final String hash = asked.sha256().strip().toLowerCase(Locale.ROOT);
            final Optional<TextRow> text = version.label().equals(asked.label())
                    ? this.documents.texts(version.id()).stream().filter(row -> row.sha256().equals(hash)).findFirst()
                    : Optional.empty();
            if (text.isEmpty()) {
                stale.add(new AgreementViews.Current(slug, version.label()));
            } else {
                prepared.add(new Prepared(document, version, text.get()));
            }
        }
        if (!stale.isEmpty()) {
            throw ApiException.conflict(ProblemType.LEGAL_STALE, "The text changed since it was shown; read the "
                    + "current version and agree again").with("current", stale);
        }
        if (!this.agreements.lockActivePerson(person.id())) {
            throw ApiException.unauthorized("The account is disabled or no longer exists");
        }
        final Instant now = this.clock.instant();
        for (final Prepared agreed : prepared) {
            if (this.agreements.exists(person.id(), agreed.version().id())) {
                continue;
            }
            this.agreements.insert(new LegalAgreementQueries.AgreementRow(UUID.randomUUID(), person.id(),
                    agreed.document().id(), agreed.version().id(), agreed.version().label(),
                    agreed.text().language(), agreed.text().sha256(), now, channel.name()));
            this.securityEvents.event(SecurityEventKind.LEGAL_ACCEPTED).actor(person).subject(person)
                    .detail("document", agreed.document().slug()).detail("label", agreed.version().label())
                    .detail("language", agreed.text().language()).record();
        }
        return this.mine(person);
    }

    /**
     * Returns who agreed to a version and which active people have not.
     *
     * @param viewer the administrator
     * @param slug   the document's slug
     * @param label  the version's label, or {@code null} for the current version
     * @return the lists
     * @throws ApiException with status 403 unless {@code viewer} is an active administrator, or 404 if there is no
     *                      such published version
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgreementViews.DocumentAgreements who(@NotNull final UserEntity viewer, @NotNull final String slug,
                                                 @Nullable final String label) {
        LegalDocuments.requireAdministrator(viewer);
        final DocumentRow document = this.documents.document(slug)
                .orElseThrow(() -> ApiException.notFound("There is no legal document " + slug));
        final VersionRow version = (label == null || label.isBlank()
                ? Optional.ofNullable(document.currentVersionId()).flatMap(this.documents::version)
                : this.documents.version(document.id(), label))
                .filter(VersionRow::published)
                .orElseThrow(() -> ApiException.notFound("There is no such published version of " + slug));
        final List<AgreementViews.Agreed> agreed = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (final AgreedRow row : this.agreements.agreed(document.id(), version.agreementEpoch())) {
            if (seen.add(row.username())) {
                agreed.add(new AgreementViews.Agreed(row.username(), row.displayName(), row.label(),
                        row.language(), row.sha256(), row.acceptedAt()));
            }
        }
        agreed.sort((left, right) -> left.username().compareTo(right.username()));
        final List<AgreementViews.Missing> missing = this.agreements.activePeople().stream()
                .filter(person -> !seen.contains(person.username()))
                .map(person -> new AgreementViews.Missing(person.username(), person.displayName())).toList();
        return new AgreementViews.DocumentAgreements(slug, version.label(), agreed, missing);
    }

    /**
     * Returns who agreed to a version as CSV, for the operator's records.
     *
     * @param viewer the administrator
     * @param slug   the document's slug
     * @param label  the version's label, or {@code null} for the current version
     * @return the CSV text with a header line, one line per person whose agreement counts
     * @throws ApiException with status 403 unless {@code viewer} is an active administrator, or 404 if there is no
     *                      such published version
     */
    @NotNull
    @Transactional(readOnly = true)
    public String csv(@NotNull final UserEntity viewer, @NotNull final String slug, @Nullable final String label) {
        final AgreementViews.DocumentAgreements who = this.who(viewer, slug, label);
        final StringBuilder csv = new StringBuilder("document,version,username,display_name,agreed_label,language,"
                + "sha256,accepted_at\r\n");
        for (final AgreementViews.Agreed row : who.agreed()) {
            csv.append(cell(who.slug())).append(',').append(cell(who.label())).append(',')
                    .append(cell(row.username())).append(',').append(cell(row.displayName())).append(',')
                    .append(cell(row.label())).append(',').append(cell(row.language())).append(',')
                    .append(cell(row.sha256())).append(',').append(cell(row.acceptedAt().toString())).append("\r\n");
        }
        return csv.toString();
    }

    /**
     * Quotes one CSV cell. A cell that a spreadsheet would read as a formula gets a leading apostrophe.
     *
     * @param value the value
     * @return the quoted cell
     */
    @NotNull
    static String cell(@NotNull final String value) {
        final String safe = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        return '"' + safe.replace("\"", "\"\"") + '"';
    }

    /**
     * An agreement checked and ready to record.
     *
     * @param document the document
     * @param version  its current version
     * @param text     the text whose hash was sent
     */
    private record Prepared(@NotNull DocumentRow document, @NotNull VersionRow version, @NotNull TextRow text) {
    }
}
