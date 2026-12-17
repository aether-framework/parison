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
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentKind;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries.DocumentRow;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries.TextRow;
import de.splatgames.parison.server.platform.legal.document.persistence.LegalDocumentQueries.VersionRow;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The operator's legal documents: creating them, writing drafts per language, publishing versions and reading them.
 *
 * <p>A version is a draft until it is published; from then on its texts never change, so the hash a person agreed
 * to always names the text they read. Publishing decides the version's agreement round: the first published version
 * opens round 1, a version published with {@code reagree} opens the next round, one published without it stays in
 * the round of the current version, and the agreements of that round stay valid. Publishing locks the document row,
 * so an agreement to the same document waits for it and then sees the new current version.
 *
 * <p>Several administrators may work on a draft. Each save gives it a new revision, and saving, deleting and
 * publishing name the revision their administrator saw: when the draft has another one by now nothing changes, and the
 * answer holds the stored texts. Deleting a whole document names the revisions of all its drafts. So nobody overwrites,
 * deletes or publishes a text they never saw.
 *
 * <p>Only a version that has been current is readable outside the administration. What binds people (publishing, making
 * current, deleting and a document's properties) asks the administrator to confirm who they are and is in the security
 * log.
 *
 * <p>Every change but reading is for active administrators. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LegalDocuments {

    /**
     * The longest text of one language, in characters.
     */
    public static final int MAX_BODY = 200_000;

    /**
     * A slug: a lower-case letter, then letters, digits and hyphens.
     */
    @NotNull
    private static final Pattern SLUG = Pattern.compile("[a-z][a-z0-9-]{0,47}");

    /**
     * A label: it is a part of the version's address, so it holds only characters every server and browser passes
     * on, and starts with a letter or a digit, because {@code .} and {@code ..} name other addresses.
     */
    @NotNull
    private static final Pattern LABEL = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} ._+,()-]{0,63}");

    /**
     * The reserved label that names the current version.
     */
    @NotNull
    public static final String CURRENT = "current";

    /**
     * The tables.
     */
    @NotNull
    private final LegalDocumentQueries queries;

    /**
     * The templates.
     */
    @NotNull
    private final LegalTemplates templates;

    /**
     * The settings, for the fallback language.
     */
    @NotNull
    private final LegalSettings settings;

    /**
     * The check of a recent proof for sensitive changes.
     */
    @NotNull
    private final SecondFactors secondFactors;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents securityEvents;

    /**
     * Tells listeners that the documents changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param queries        the tables
     * @param templates      the templates
     * @param settings       the settings, for the fallback language
     * @param secondFactors  the check of a recent proof for sensitive changes
     * @param securityEvents the security log
     * @param events         tells listeners that the documents changed
     * @param clock          the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalDocuments(@NotNull final LegalDocumentQueries queries,
                          @NotNull final LegalTemplates templates,
                          @NotNull final LegalSettings settings,
                          @NotNull final SecondFactors secondFactors,
                          @NotNull final SecurityEvents securityEvents,
                          @NotNull final ApplicationEventPublisher events,
                          @NotNull final Clock clock) {
        this.queries = Objects.requireNonNull(queries, "queries");
        this.templates = Objects.requireNonNull(templates, "templates");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.secondFactors = Objects.requireNonNull(secondFactors, "secondFactors");
        this.securityEvents = Objects.requireNonNull(securityEvents, "securityEvents");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Refuses everyone but an active administrator.
     *
     * @param actor the person asking
     * @throws ApiException with status 403 unless {@code actor} is an active administrator
     */
    public static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only an administrator manages the legal documents");
        }
    }

    /**
     * Lists the documents with a current version that a reader may see.
     *
     * @param signedIn whether the reader is signed in; otherwise only public documents are listed
     * @param language the reader's language
     * @return the documents in their order
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<LegalDocumentViews.DocumentSummary> index(final boolean signedIn, @NotNull final String language) {
        final String fallback = this.settings.fallbackLanguage();
        final List<LegalDocumentViews.DocumentSummary> result = new ArrayList<>();
        for (final DocumentRow document : this.queries.documents()) {
            if (document.currentVersionId() == null || (!signedIn && !document.publicReading())) {
                continue;
            }
            final VersionRow version = this.queries.version(document.currentVersionId()).orElseThrow();
            final List<TextRow> texts = this.queries.texts(version.id());
            if (texts.isEmpty()) {
                continue;
            }
            final TextRow text = choose(texts, language, fallback);
            result.add(new LegalDocumentViews.DocumentSummary(document.slug(), kind(document), text.title(),
                    text.language(), version.label(), version.effectiveAt(),
                    Objects.requireNonNull(version.publishedAt(), "publishedAt"), document.needsAgreement(),
                    document.publicReading()));
        }
        return List.copyOf(result);
    }

    /**
     * Reads a version of a document that is or was the current one.
     *
     * @param slug     the document's slug
     * @param label    the version's label, or {@code null} or {@code current} for the current version
     * @param language the reader's language
     * @param signedIn whether the reader is signed in
     * @return the text
     * @throws ApiException with status 404 if there is no such document, the version was never current, or the
     *                      document is not public and the reader is not signed in
     */
    @NotNull
    @Transactional(readOnly = true)
    public LegalDocumentViews.DocumentText read(@NotNull final String slug, @Nullable final String label,
                                                @NotNull final String language, final boolean signedIn) {
        final DocumentRow document = this.queries.document(slug)
                .filter(found -> signedIn || found.publicReading())
                .orElseThrow(() -> ApiException.notFound("There is no legal document " + slug));
        final VersionRow version;
        if (label == null || CURRENT.equals(label)) {
            if (document.currentVersionId() == null) {
                throw ApiException.notFound("The legal document " + slug + " has no current version yet");
            }
            version = this.queries.version(document.currentVersionId()).orElseThrow();
        } else {
            version = this.queries.version(document.id(), label).filter(found -> found.firstCurrentAt() != null)
                    .orElseThrow(() -> ApiException.notFound("The legal document " + slug + " has no published "
                            + "version " + label));
        }
        final List<TextRow> texts = this.queries.texts(version.id());
        if (texts.isEmpty()) {
            throw ApiException.notFound("The version " + version.label() + " has no text");
        }
        final TextRow text = choose(texts, language, this.settings.fallbackLanguage());
        return new LegalDocumentViews.DocumentText(document.slug(), kind(document), version.label(),
                version.id().equals(document.currentVersionId()), text.language(),
                texts.stream().map(TextRow::language).toList(), text.title(), text.summary(), text.body(),
                text.sha256(), version.effectiveAt(), Objects.requireNonNull(version.publishedAt(), "publishedAt"),
                version.changeNote(), document.needsAgreement());
    }

    /**
     * Lists every document with its versions.
     *
     * @param viewer the administrator
     * @return the documents
     * @throws ApiException with status 403 unless {@code viewer} is an active administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public LegalDocumentViews.DocumentList list(@NotNull final UserEntity viewer) {
        requireAdministrator(viewer);
        return new LegalDocumentViews.DocumentList(this.queries.documents().stream().map(this::admin).toList());
    }

    /**
     * Returns one document with its versions.
     *
     * @param viewer the administrator
     * @param slug   the slug
     * @return the document
     * @throws ApiException with status 403 unless {@code viewer} is an active administrator, or 404 if there is no
     *                      such document
     */
    @NotNull
    @Transactional(readOnly = true)
    public LegalDocumentViews.AdminDocument get(@NotNull final UserEntity viewer, @NotNull final String slug) {
        requireAdministrator(viewer);
        return this.admin(this.find(slug));
    }

    /**
     * Creates a document without versions.
     *
     * @param actor    the administrator
     * @param document the new document
     * @return the document
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 422 if a value breaks a
     *                      rule, or 409 if the slug is taken
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.AdminDocument create(@NotNull final UserEntity actor,
                                                   @NotNull final LegalDocumentViews.NewDocument document) {
        requireAdministrator(actor);
        final String slug = document.slug() == null ? "" : document.slug().strip();
        if (!SLUG.matcher(slug).matches()) {
            throw ApiException.invalid("A slug is 1 to 48 lower-case letters, digits and hyphens, starting with a "
                    + "letter");
        }
        if (document.kind() == null) {
            throw ApiException.invalid("A legal document needs a kind");
        }
        if (this.queries.document(slug).isPresent()) {
            throw ApiException.conflict("There is already a legal document " + slug);
        }
        final int position = document.position() == null ? this.queries.maxPosition() + 1 : document.position();
        final DocumentRow row = new DocumentRow(UUID.randomUUID(), slug, document.kind().name(),
                document.needsAgreement(), document.publicReading(), position, null, this.clock.instant());
        this.queries.insertDocument(row, actor.id());
        this.changed(actor, row, "CREATED");
        return this.admin(row);
    }

    /**
     * Changes the properties of a document. Switching {@code needsAgreement} off ends the agreement step for it at
     * once; switching it on asks everyone who has not agreed to the current version's round. A sensitive change.
     *
     * @param actor  the administrator
     * @param slug   the slug
     * @param change the change; absent values stay
     * @return the document
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, or 404 if there is no
     *                      such document
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.AdminDocument change(@NotNull final UserEntity actor, @NotNull final String slug,
                                                   @NotNull final LegalDocumentViews.DocumentChange change) {
        this.requireSensitive(actor);
        final DocumentRow before = this.lock(slug);
        final DocumentRow after = new DocumentRow(before.id(), before.slug(),
                change.kind() == null ? before.kind() : change.kind().name(),
                change.needsAgreement() == null ? before.needsAgreement() : change.needsAgreement(),
                change.publicReading() == null ? before.publicReading() : change.publicReading(),
                change.position() == null ? before.position() : change.position(),
                before.currentVersionId(), before.createdAt());
        if (!after.equals(before)) {
            this.queries.updateDocument(after);
            this.changed(actor, after, "CHANGED");
        }
        return this.admin(after);
    }

    /**
     * Deletes a document that was never published, with its drafts. A sensitive change.
     *
     * @param actor     the administrator
     * @param slug      the slug
     * @param revisions the revision of every draft the administrator saw, in any order; empty if they saw none
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 404 if there is no such
     *                      document, 409 if a version of it was published, because what people agreed to stays, or 409
     *                      with the property {@code currentDocument} if its drafts are not exactly the ones named
     */
    @Transactional
    public void delete(@NotNull final UserEntity actor, @NotNull final String slug,
                       @NotNull final Set<String> revisions) {
        Objects.requireNonNull(revisions, "revisions");
        this.requireSensitive(actor);
        final DocumentRow document = this.lock(slug);
        final List<VersionRow> versions = this.queries.versions(document.id());
        if (versions.stream().anyMatch(VersionRow::published)) {
            throw ApiException.conflict("A legal document with a published version stays; switch off its "
                    + "agreement or reading instead");
        }
        final Set<String> stored = versions.stream().map(version -> version.revision().toString())
                .collect(Collectors.toUnmodifiableSet());
        if (!stored.equals(revisions)) {
            throw ApiException.conflict(ProblemType.LEGAL_DRAFT_STALE, "The drafts of " + slug + " were changed since "
                    + "you last saw them").with("currentDocument", this.admin(document));
        }
        this.queries.deleteDocument(document.id());
        this.changed(actor, document, "DELETED");
    }

    /**
     * Creates a draft: empty, copied from a version or started from a template.
     *
     * @param actor the administrator
     * @param slug  the document's slug
     * @param draft the new draft
     * @return the draft
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 404 if the document,
     *                      the version to copy or the template is missing, 422 if the label breaks a rule, or 409 if
     *                      the label is taken
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.AdminVersion createDraft(@NotNull final UserEntity actor, @NotNull final String slug,
                                                       @NotNull final LegalDocumentViews.NewDraft draft) {
        requireAdministrator(actor);
        final DocumentRow document = this.lock(slug);
        final String label = checkLabel(draft.label());
        if (this.queries.version(document.id(), label).isPresent()) {
            throw ApiException.conflict("The legal document " + slug + " already has a version " + label);
        }
        final List<TextRow> texts = new ArrayList<>();
        final UUID id = UUID.randomUUID();
        if (draft.copyFrom() != null && !draft.copyFrom().isBlank()) {
            final VersionRow source = CURRENT.equals(draft.copyFrom())
                    ? Optional.ofNullable(document.currentVersionId()).flatMap(this.queries::version)
                    .orElseThrow(() -> ApiException.notFound("The legal document " + slug + " has no current "
                            + "version to copy"))
                    : this.queries.version(document.id(), draft.copyFrom())
                    .orElseThrow(() -> ApiException.notFound("There is no version " + draft.copyFrom()));
            for (final TextRow text : this.queries.texts(source.id())) {
                texts.add(new TextRow(id, text.language(), text.title(), text.summary(), text.body(),
                        text.sha256()));
            }
        } else if (draft.template() != null && !draft.template().isBlank()) {
            for (final LegalDocumentViews.TemplateText text : this.templates.texts(draft.template())) {
                texts.add(new TextRow(id, text.language(), text.title(), null, text.body(),
                        LegalTexts.sha256(text.body())));
            }
        }
        final VersionRow row = new VersionRow(id, document.id(), label, "DRAFT", false, 0, null, null,
                this.clock.instant(), null, id, null);
        this.queries.insertVersion(row, actor.id());
        this.queries.replaceTexts(id, texts);
        return this.version(document, row);
    }

    /**
     * Replaces the texts and the change note of a draft.
     *
     * @param actor  the administrator
     * @param slug   the document's slug
     * @param label  the draft's label
     * @param change the new texts, with the revision they are based on; they replace all texts of the draft
     * @return the draft
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 404 if there is no such
     *                      draft, 409 with the property {@code current} if the draft has another revision or is
     *                      published by now, or 422 if a text breaks a rule or no revision is given
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.AdminVersion saveDraft(@NotNull final UserEntity actor, @NotNull final String slug,
                                                     @NotNull final String label,
                                                     @NotNull final LegalDocumentViews.DraftChange change) {
        requireAdministrator(actor);
        final DocumentRow document = this.lock(slug);
        final VersionRow version = this.draftOf(document, label, change.revision());
        final String note = change.changeNote() == null || change.changeNote().isBlank()
                ? null : change.changeNote().strip();
        if (note != null && note.length() > 500) {
            throw ApiException.invalid("A change note has at most 500 characters");
        }
        requireStorable("The change note", note);
        final List<TextRow> texts = new ArrayList<>();
        final Set<String> languages = new HashSet<>();
        for (final LegalDocumentViews.TextChange text : change.texts() == null
                ? List.<LegalDocumentViews.TextChange>of() : change.texts()) {
            texts.add(checkText(version.id(), text, languages));
        }
        this.queries.updateDraft(version.id(), note, UUID.randomUUID());
        this.queries.replaceTexts(version.id(), texts);
        return this.version(document, this.queries.version(version.id()).orElseThrow());
    }

    /**
     * Deletes a draft. A sensitive change: its texts are gone.
     *
     * @param actor    the administrator
     * @param slug     the document's slug
     * @param label    the draft's label
     * @param revision the revision the administrator saw, or {@code null} if the request named none
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 404 if there is no such
     *                      draft, 409 with the property {@code current} if the draft has another revision or is
     *                      published by now, or 422 if no revision is given
     */
    @Transactional
    public void deleteDraft(@NotNull final UserEntity actor, @NotNull final String slug,
                            @NotNull final String label, @Nullable final String revision) {
        this.requireSensitive(actor);
        final DocumentRow document = this.lock(slug);
        this.queries.deleteDraft(this.draftOf(document, label, revision).id());
        this.securityEvents.event(SecurityEventKind.LEGAL_DOCUMENT_CHANGED).actor(actor)
                .detail("document", slug).detail("change", "DRAFT_DELETED").detail("label", label)
                .detail("needsAgreement", document.needsAgreement()).record();
    }

    /**
     * Publishes a draft. From then on its texts never change. A sensitive change.
     *
     * @param actor   the administrator
     * @param slug    the document's slug
     * @param label   the draft's label
     * @param publish how to publish it, with the revision the administrator read
     * @return the published version
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 404 if there is no such
     *                      draft, 409 with the property {@code current} if the draft has another revision or is
     *                      published by now, or 422 if no revision is given or, with the property {@code errors}
     *                      listing every reason, if it cannot be published
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.AdminVersion publish(@NotNull final UserEntity actor, @NotNull final String slug,
                                                   @NotNull final String label,
                                                   @NotNull final LegalDocumentViews.Publish publish) {
        this.requireSensitive(actor);
        final DocumentRow document = this.lock(slug);
        final VersionRow draft = this.draftOf(document, label, publish.revision());
        final LocalDate effectiveAt = publish.effectiveAt();
        if (effectiveAt != null && (effectiveAt.getYear() < 1 || effectiveAt.getYear() > 9999)) {
            throw ApiException.invalid("The day a version applies from lies in the years 1 to 9999");
        }
        final List<TextRow> texts = this.queries.texts(draft.id());
        final List<LegalDocumentViews.PublishError> errors = this.check(texts);
        if (!errors.isEmpty()) {
            throw ApiException.invalid(ProblemType.LEGAL_PUBLISH_INVALID, "The version " + label + " cannot be "
                    + "published yet").with("errors", errors);
        }
        final boolean reagree = publish.reagree() == null || publish.reagree();
        final boolean makeCurrent = publish.makeCurrent() == null || publish.makeCurrent();
        final int epoch = reagree ? this.queries.maxEpoch(document.id()) + 1
                : Optional.ofNullable(document.currentVersionId()).flatMap(this.queries::version)
                .map(VersionRow::agreementEpoch).orElse(1);
        final Instant now = this.clock.instant();
        if (!this.queries.publish(draft.id(), reagree, epoch, effectiveAt, now, actor.id())) {
            throw ApiException.conflict("The version " + label + " is published already");
        }
        DocumentRow after = document;
        if (makeCurrent) {
            this.queries.setCurrent(document.id(), draft.id(), now);
            after = new DocumentRow(document.id(), document.slug(), document.kind(), document.needsAgreement(),
                    document.publicReading(), document.position(), draft.id(), document.createdAt());
        }
        this.securityEvents.event(SecurityEventKind.LEGAL_PUBLISHED).actor(actor)
                .detail("document", slug).detail("label", label).detail("reagree", reagree)
                .detail("current", makeCurrent).record();
        this.events.publishEvent(new LegalChanged());
        return this.version(after, this.queries.version(draft.id()).orElseThrow());
    }

    /**
     * Makes a published version the current one, for example to go back to an earlier version. A sensitive change.
     *
     * @param actor the administrator
     * @param slug  the document's slug
     * @param label the version's label
     * @return the document
     * @throws ApiException with status 403 unless {@code actor} is an active administrator, 404 if there is no such
     *                      published version
     */
    @NotNull
    @Transactional
    public LegalDocumentViews.AdminDocument makeCurrent(@NotNull final UserEntity actor, @NotNull final String slug,
                                                        @NotNull final String label) {
        this.requireSensitive(actor);
        final DocumentRow document = this.lock(slug);
        final VersionRow version = this.queries.version(document.id(), label).filter(VersionRow::published)
                .orElseThrow(() -> ApiException.notFound("There is no published version " + label));
        if (!version.id().equals(document.currentVersionId())) {
            this.queries.setCurrent(document.id(), version.id(), this.clock.instant());
            this.securityEvents.event(SecurityEventKind.LEGAL_PUBLISHED).actor(actor)
                    .detail("document", slug).detail("label", label).detail("reagree", version.reagree())
                    .detail("current", true).record();
            this.events.publishEvent(new LegalChanged());
        }
        return this.admin(this.find(slug));
    }

    /**
     * Lists every reason the texts of a draft cannot be published.
     *
     * @param texts the texts
     * @return the reasons, empty if it can be published
     */
    @NotNull
    private List<LegalDocumentViews.PublishError> check(@NotNull final List<TextRow> texts) {
        final List<LegalDocumentViews.PublishError> errors = new ArrayList<>();
        if (texts.isEmpty()) {
            errors.add(new LegalDocumentViews.PublishError("NO_TEXT", null, "The version has no text yet"));
            return errors;
        }
        final String fallback = this.settings.fallbackLanguage();
        if (texts.stream().noneMatch(text -> text.language().equals(fallback))) {
            errors.add(new LegalDocumentViews.PublishError("FALLBACK_LANGUAGE_MISSING", fallback,
                    "The version needs a text in " + fallback + ", the language shown when a reader's is missing"));
        }
        for (final TextRow text : texts) {
            if (text.body().isBlank()) {
                errors.add(new LegalDocumentViews.PublishError("EMPTY_TEXT", text.language(),
                        "The text in " + text.language() + " is empty"));
            }
            if (LegalTexts.tooComplex(text.body())) {
                errors.add(new LegalDocumentViews.PublishError("TOO_COMPLEX", text.language(),
                        "The text in " + text.language() + " nests quotes or lists too deeply or has too many emphasis "
                                + "marks in one paragraph for a browser to show"));
            }
            for (final String placeholder : LegalTexts.placeholders(text.body())) {
                errors.add(new LegalDocumentViews.PublishError("UNRESOLVED_PLACEHOLDER", text.language(),
                        "The text in " + text.language() + " still holds the placeholder [[" + placeholder + "]]"));
            }
        }
        return errors;
    }

    /**
     * Checks one text of a draft.
     *
     * @param versionId the draft
     * @param text      the text
     * @param seen      the languages seen so far; the text's is added
     * @return the row to store
     * @throws ApiException with status 422 if the text breaks a rule
     */
    @NotNull
    private static TextRow checkText(@NotNull final UUID versionId, @NotNull final LegalDocumentViews.TextChange text,
                                     @NotNull final Set<String> seen) {
        final String language = text.language() == null ? "" : text.language().strip().toLowerCase(Locale.ROOT);
        if (!LegalSettings.LANGUAGE.matcher(language).matches()) {
            throw ApiException.invalid("A text's language is a language tag such as en, de or ja");
        }
        if (!seen.add(language)) {
            throw ApiException.invalid("The draft has two texts in " + language);
        }
        final String title = text.title() == null ? "" : text.title().strip();
        if (title.isEmpty() || title.length() > 120) {
            throw ApiException.invalid("The title in " + language + " has 1 to 120 characters");
        }
        final String summary = text.summary() == null || text.summary().isBlank() ? null : text.summary().strip();
        if (summary != null && summary.length() > 600) {
            throw ApiException.invalid("The summary in " + language + " has at most 600 characters");
        }
        requireStorable("The title in " + language, title);
        requireStorable("The summary in " + language, summary);
        requireStorable("The text in " + language, text.body());
        final String body = LegalTexts.normalize(text.body() == null ? "" : text.body());
        if (body.length() > MAX_BODY) {
            throw ApiException.tooLarge("The text in " + language + " has more than " + MAX_BODY + " characters");
        }
        return new TextRow(versionId, language, title, summary, body, LegalTexts.sha256(body));
    }

    /**
     * Refuses a text the database cannot hold.
     *
     * @param what names the text at the start of the sentence for the administrator
     * @param text the text, or {@code null}
     * @throws ApiException with status 422 if the text holds U+0000 or half a character
     */
    private static void requireStorable(@NotNull final String what, @Nullable final String text) {
        if (text != null && !LegalDocumentQueries.storable(text)) {
            throw ApiException.invalid(what + " holds a character that cannot be stored (U+0000 or half of a surrogate "
                    + "pair)");
        }
    }

    /**
     * Checks a label.
     *
     * @param label the label
     * @return the label without surrounding white space
     * @throws ApiException with status 422 if it breaks a rule
     */
    @NotNull
    private static String checkLabel(@Nullable final String label) {
        final String stripped = label == null ? "" : label.strip();
        if (!LABEL.matcher(stripped).matches() || CURRENT.equalsIgnoreCase(stripped)) {
            throw ApiException.invalid("A label has 1 to 64 letters, digits, spaces and . _ - + , ( ), starts with a "
                    + "letter or a digit, and is not \"current\"");
        }
        return stripped;
    }

    /**
     * Picks the text to show: the reader's language, otherwise the fallback language, otherwise the first.
     *
     * @param texts    the texts, at least one
     * @param language the reader's language
     * @param fallback the fallback language
     * @return the text
     */
    @NotNull
    public static TextRow choose(@NotNull final List<TextRow> texts, @NotNull final String language,
                                 @NotNull final String fallback) {
        final String wanted = language.toLowerCase(Locale.ROOT);
        return texts.stream().filter(text -> text.language().equals(wanted)).findFirst()
                .or(() -> texts.stream().filter(text -> wanted.startsWith(text.language() + "-")).findFirst())
                .or(() -> texts.stream().filter(text -> text.language().equals(fallback)).findFirst())
                .orElse(texts.getFirst());
    }

    /**
     * Finds a document.
     *
     * @param slug the slug
     * @return the document
     * @throws ApiException with status 404 if there is none
     */
    @NotNull
    private DocumentRow find(@NotNull final String slug) {
        return this.queries.document(slug)
                .orElseThrow(() -> ApiException.notFound("There is no legal document " + slug));
    }

    /**
     * Finds and locks a document.
     *
     * @param slug the slug
     * @return the document
     * @throws ApiException with status 404 if there is none
     */
    @NotNull
    private DocumentRow lock(@NotNull final String slug) {
        return this.queries.lockDocument(slug)
                .orElseThrow(() -> ApiException.notFound("There is no legal document " + slug));
    }

    /**
     * Lets only an active administrator with a recent proof of who they are change what binds people.
     *
     * @param actor the person asking
     * @throws ApiException with status 403 unless {@code actor} is an active administrator who recently proved who
     *                      they are
     */
    private void requireSensitive(@NotNull final UserEntity actor) {
        requireAdministrator(actor);
        this.secondFactors.requireSensitiveAdministration();
    }

    /**
     * Finds a draft in the revision an administrator saw. The caller holds the document's lock, so the draft keeps
     * that revision until the transaction ends.
     *
     * @param document the document
     * @param label    the label
     * @param revision the revision they saw, or {@code null} if the request named none
     * @return the draft
     * @throws ApiException with status 404 if there is no such version, 422 without a revision, or 409 with the stored
     *                      version as {@code current} if it has another revision or is published
     */
    @NotNull
    private VersionRow draftOf(@NotNull final DocumentRow document, @NotNull final String label,
                               @Nullable final String revision) {
        final VersionRow version = this.queries.version(document.id(), label)
                .orElseThrow(() -> ApiException.notFound("There is no version " + label));
        if (revision == null || revision.isBlank()) {
            throw ApiException.invalid("Name the revision of the draft you saw");
        }
        if (version.published()) {
            throw ApiException.conflict(ProblemType.LEGAL_DRAFT_STALE, "The version " + label + " is published and "
                    + "never changes; write a new draft instead").with("current", this.version(document, version));
        }
        if (!version.revision().toString().equals(revision)) {
            throw ApiException.conflict(ProblemType.LEGAL_DRAFT_STALE, "The draft " + label + " was changed since you "
                    + "last saw it").with("current", this.version(document, version));
        }
        return version;
    }

    /**
     * Logs a change of a document and tells listeners.
     *
     * @param actor    the administrator
     * @param document the document
     * @param change   {@code CREATED}, {@code CHANGED} or {@code DELETED}
     */
    private void changed(@NotNull final UserEntity actor, @NotNull final DocumentRow document,
                         @NotNull final String change) {
        this.securityEvents.event(SecurityEventKind.LEGAL_DOCUMENT_CHANGED).actor(actor)
                .detail("document", document.slug()).detail("change", change)
                .detail("needsAgreement", document.needsAgreement()).record();
        this.events.publishEvent(new LegalChanged());
    }

    /**
     * Builds the administration view of a document.
     *
     * @param document the document
     * @return the view
     */
    @NotNull
    private LegalDocumentViews.AdminDocument admin(@NotNull final DocumentRow document) {
        final List<VersionRow> versions = this.queries.versions(document.id());
        final String current = versions.stream().filter(version -> version.id().equals(document.currentVersionId()))
                .map(VersionRow::label).findFirst().orElse(null);
        return new LegalDocumentViews.AdminDocument(document.slug(), kind(document), document.needsAgreement(),
                document.publicReading(), document.position(), current, document.createdAt(),
                versions.stream().map(version -> this.version(document, version)).toList());
    }

    /**
     * Builds the administration view of a version.
     *
     * @param document the document
     * @param version  the version
     * @return the view
     */
    @NotNull
    private LegalDocumentViews.AdminVersion version(@NotNull final DocumentRow document,
                                                    @NotNull final VersionRow version) {
        return new LegalDocumentViews.AdminVersion(version.label(), version.state(),
                version.id().equals(document.currentVersionId()), version.reagree(),
                version.published() ? version.agreementEpoch() : null, version.effectiveAt(), version.changeNote(),
                version.createdAt(), version.publishedAt(),
                version.published() ? null : version.revision().toString(),
                this.queries.texts(version.id()).stream().map(text -> new LegalDocumentViews.VersionText(
                        text.language(), text.title(), text.summary(), text.body(), text.sha256())).toList());
    }

    /**
     * Reads the kind of a document.
     *
     * @param document the document
     * @return the kind; {@code OTHER} for a name this build does not know
     */
    @NotNull
    private static LegalDocumentKind kind(@NotNull final DocumentRow document) {
        try {
            return LegalDocumentKind.valueOf(document.kind());
        } catch (final IllegalArgumentException unknown) {
            return LegalDocumentKind.OTHER;
        }
    }
}
