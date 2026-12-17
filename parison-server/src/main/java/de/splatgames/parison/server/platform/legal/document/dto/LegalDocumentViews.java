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
package de.splatgames.parison.server.platform.legal.document.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response records of the operator's legal documents.
 *
 * <p>A document has versions; each version has a label the operator chooses (any text, such as {@code 2026-12},
 * {@code 3.1} or {@code v4}), a state ({@code DRAFT} or {@code PUBLISHED}) and one text per language. The text is
 * Markdown; its {@code sha256} identifies exactly what a person read when they agree.
 *
 * <p>All records are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegalDocumentViews {

    /**
     * Not instantiable: the class only groups records.
     */
    private LegalDocumentViews() {
        throw new AssertionError("no instances");
    }

    /**
     * A document as the legal index lists it: its current version's title in the reader's language.
     *
     * @param slug           the document's slug
     * @param kind           the kind of document
     * @param title          the title of the current version in {@code language}
     * @param language       the language of the title
     * @param currentLabel   the label of the current version
     * @param effectiveAt    the day the current version applies from, or {@code null} if it did not say
     * @param publishedAt    when the current version was published
     * @param needsAgreement whether people must agree to it
     * @param publicReading  whether it is readable without signing in
     */
    @Schema(description = "A document with a current version, as the legal index lists it.")
    public record DocumentSummary(
            @Schema(description = "The document's slug.", example = "privacy") @NotNull String slug,
            @Schema(description = "The kind of document.") @NotNull LegalDocumentKind kind,
            @Schema(description = "The title of the current version.", example = "Privacy policy")
            @NotNull String title,
            @Schema(description = "The language of the title.", example = "en") @NotNull String language,
            @Schema(description = "The operator's label of the current version.", example = "2026-12")
            @NotNull String currentLabel,
            @Schema(description = "The day the current version applies from, a plain date; absent if it "
                    + "did not say.", example = "2026-12-01") @Nullable LocalDate effectiveAt,
            @Schema(description = "When the current version was published.") @NotNull Instant publishedAt,
            @Schema(description = "Whether people must agree to it.") boolean needsAgreement,
            @Schema(description = "Whether it is readable without signing in.") boolean publicReading) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentSummary {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(currentLabel, "currentLabel");
            Objects.requireNonNull(publishedAt, "publishedAt");
        }
    }

    /**
     * One published version of a document in one language, for reading.
     *
     * @param slug           the document's slug
     * @param kind           the kind of document
     * @param label          the version's label
     * @param current        whether it is the current version
     * @param language       the language of the text, which may differ from the one asked for
     * @param languages      every language the version has
     * @param title          the title
     * @param summary        a short summary, or {@code null}
     * @param body           the text as Markdown
     * @param sha256         the hash of the normalized text, to send back when agreeing
     * @param effectiveAt    the day the version applies from, or {@code null}
     * @param publishedAt    when it was published
     * @param changeNote     what changed against the version before, or {@code null}
     * @param needsAgreement whether people must agree to the document
     */
    @Schema(description = "A published version of a document in one language.")
    public record DocumentText(
            @Schema(description = "The document's slug.", example = "terms") @NotNull String slug,
            @Schema(description = "The kind of document.") @NotNull LegalDocumentKind kind,
            @Schema(description = "The operator's label of the version.", example = "3.1") @NotNull String label,
            @Schema(description = "Whether it is the current version.") boolean current,
            @Schema(description = "The language of the text: the one asked for if the version has it, otherwise "
                    + "the server's fallback language, otherwise the first the version has.", example = "de")
            @NotNull String language,
            @Schema(description = "Every language the version has.") @NotNull @Unmodifiable List<String> languages,
            @Schema(description = "The title.", example = "Terms of use") @NotNull String title,
            @Schema(description = "A short summary; absent if the operator wrote none.") @Nullable String summary,
            @Schema(description = "The text as Markdown. Raw HTML in it is never rendered.") @NotNull String body,
            @Schema(description = "The SHA-256 of the normalized text (UTF-8, LF line ends, trimmed) in lower-case "
                    + "hex. Sent back unchanged when agreeing.") @NotNull String sha256,
            @Schema(description = "The day the version applies from, a plain date; absent if it did not say.",
                    example = "2026-12-01") @Nullable LocalDate effectiveAt,
            @Schema(description = "When it was published.") @NotNull Instant publishedAt,
            @Schema(description = "What changed against the version before; absent if the operator wrote nothing.")
            @Nullable String changeNote,
            @Schema(description = "Whether people must agree to the document.") boolean needsAgreement) {

        /**
         * Checks the values and copies the list.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentText {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(language, "language");
            languages = List.copyOf(languages);
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(sha256, "sha256");
            Objects.requireNonNull(publishedAt, "publishedAt");
        }
    }

    /**
     * Every document, for the administration.
     *
     * @param documents the documents in their order
     */
    @Schema(description = "Every document, drafts included, in their order.")
    public record DocumentList(@NotNull @Unmodifiable List<AdminDocument> documents) {

        /**
         * Copies the list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DocumentList {
            documents = List.copyOf(documents);
        }
    }

    /**
     * A document with all its versions, for the administration.
     *
     * @param slug           the slug
     * @param kind           the kind
     * @param needsAgreement whether people must agree to it
     * @param publicReading  whether it is readable without signing in
     * @param position       its place in the order
     * @param currentLabel   the label of the current version, or {@code null} while none is current
     * @param createdAt      when it was created
     * @param versions       its versions, oldest first
     */
    @Schema(description = "A document with all its versions.")
    public record AdminDocument(
            @Schema(description = "The slug, used in addresses.", example = "privacy") @NotNull String slug,
            @Schema(description = "The kind of document.") @NotNull LegalDocumentKind kind,
            @Schema(description = "Whether people must agree to its current version.") boolean needsAgreement,
            @Schema(description = "Whether it is readable without signing in.") boolean publicReading,
            @Schema(description = "Its place in the order, smallest first.") int position,
            @Schema(description = "The label of the current version; absent while none is current.")
            @Nullable String currentLabel,
            @Schema(description = "When it was created.") @NotNull Instant createdAt,
            @Schema(description = "Its versions, oldest first.") @NotNull @Unmodifiable List<AdminVersion> versions) {

        /**
         * Checks the values and copies the list.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AdminDocument {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(createdAt, "createdAt");
            versions = List.copyOf(versions);
        }
    }

    /**
     * A version with its texts, for the administration.
     *
     * @param label          the label
     * @param state          {@code DRAFT} or {@code PUBLISHED}
     * @param current        whether it is the current version
     * @param reagree        whether publishing it asked everyone to agree again; {@code false} for a draft
     * @param agreementEpoch the agreement round it belongs to, or {@code null} for a draft
     * @param effectiveAt    the day it applies from, or {@code null}
     * @param changeNote     what changed, or {@code null}
     * @param createdAt      when the draft was created
     * @param publishedAt    when it was published, or {@code null} for a draft
     * @param revision       names the texts of a draft as they are now, or {@code null} once published
     * @param texts          its texts per language
     */
    @Schema(description = "A version of a document with its texts.")
    public record AdminVersion(
            @Schema(description = "The operator's label.", example = "2026-12") @NotNull String label,
            @Schema(description = "DRAFT while it may change, PUBLISHED once it never changes again.",
                    allowableValues = {"DRAFT", "PUBLISHED"}) @NotNull String state,
            @Schema(description = "Whether it is the current version.") boolean current,
            @Schema(description = "Whether publishing it asked everyone to agree again.") boolean reagree,
            @Schema(description = "The agreement round: an agreement to a version of the same or a later round "
                    + "counts for this one. Absent for a draft.") @Nullable Integer agreementEpoch,
            @Schema(description = "The day it applies from, a plain date; absent if not set.",
                    example = "2026-12-01") @Nullable LocalDate effectiveAt,
            @Schema(description = "What changed against the version before.") @Nullable String changeNote,
            @Schema(description = "When the draft was created.") @NotNull Instant createdAt,
            @Schema(description = "When it was published; absent for a draft.") @Nullable Instant publishedAt,
            @Schema(description = "Names the texts of a draft as they are now; another one after every save. Saving, "
                    + "deleting and publishing the draft send it back. Absent once published.",
                    example = "6f1c9d3e-3b1c-4f0e-9a57-0f6f5c0f7a11") @Nullable String revision,
            @Schema(description = "Its texts, one per language.") @NotNull @Unmodifiable List<VersionText> texts) {

        /**
         * Checks the values and copies the list.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AdminVersion {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(createdAt, "createdAt");
            texts = List.copyOf(texts);
        }
    }

    /**
     * The text of a version in one language.
     *
     * @param language the language
     * @param title    the title
     * @param summary  the summary, or {@code null}
     * @param body     the Markdown text
     * @param sha256   the hash of the normalized text
     */
    @Schema(description = "The text of a version in one language.")
    public record VersionText(
            @Schema(description = "The language.", example = "en") @NotNull String language,
            @Schema(description = "The title.") @NotNull String title,
            @Schema(description = "A short summary.") @Nullable String summary,
            @Schema(description = "The text as Markdown.") @NotNull String body,
            @Schema(description = "The SHA-256 of the normalized text in lower-case hex.") @NotNull String sha256) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public VersionText {
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(sha256, "sha256");
        }
    }

    /**
     * A new document.
     *
     * @param slug           the slug: lower-case letters, digits and hyphens, 1 to 48 characters
     * @param kind           the kind
     * @param needsAgreement whether people must agree to it
     * @param publicReading  whether it is readable without signing in
     * @param position       its place in the order, or {@code null} for the end
     */
    @Schema(description = "A new document, without versions.")
    public record NewDocument(
            @Schema(description = "Lower-case letters, digits and hyphens, 1 to 48 characters, starting with a "
                    + "letter.", example = "privacy") @Nullable String slug,
            @Schema(description = "The kind of document.") @Nullable LegalDocumentKind kind,
            @Schema(description = "Whether people must agree to its current version.") boolean needsAgreement,
            @Schema(description = "Whether it is readable without signing in.") boolean publicReading,
            @Schema(description = "Its place in the order; absent for the end.") @Nullable Integer position) {
    }

    /**
     * A change of a document; absent values stay.
     *
     * @param kind           the new kind, or {@code null}
     * @param needsAgreement whether people must agree, or {@code null}
     * @param publicReading  whether it is public, or {@code null}
     * @param position       its new place, or {@code null}
     */
    @Schema(description = "A change of a document; absent values stay. Switching needsAgreement off ends the "
            + "agreement step for it at once.")
    public record DocumentChange(
            @Schema(description = "The kind of document.") @Nullable LegalDocumentKind kind,
            @Schema(description = "Whether people must agree to its current version.") @Nullable Boolean needsAgreement,
            @Schema(description = "Whether it is readable without signing in.") @Nullable Boolean publicReading,
            @Schema(description = "Its place in the order.") @Nullable Integer position) {
    }

    /**
     * A new draft.
     *
     * @param label    the label: 1 to 64 characters, unique within the document
     * @param copyFrom the label of a version to copy the texts from, {@code current} for the current one, or
     *                 {@code null}
     * @param template the id of a template to start from, or {@code null}; ignored when {@code copyFrom} is given
     */
    @Schema(description = "A new draft, empty, copied from a version or started from a template.")
    public record NewDraft(
            @Schema(description = "The operator's label, unique within the document: 1 to 64 letters, digits, "
                    + "spaces and . _ - + , ( ), starting with a letter or a digit; not `current`.",
                    example = "2026-12")
            @Nullable String label,
            @Schema(description = "The label of a version whose texts the draft copies, or `current`.")
            @Nullable String copyFrom,
            @Schema(description = "The id of a template whose texts in every language the draft starts with.",
                    example = "privacy") @Nullable String template) {
    }

    /**
     * The texts of a draft; they replace all its texts.
     *
     * @param revision   the revision of the draft the texts are based on
     * @param changeNote what changed against the version before, or {@code null}
     * @param texts      the texts, one per language
     */
    @Schema(description = "The texts of a draft. They replace all of the draft's texts: a language left out is "
            + "removed.")
    public record DraftChange(
            @Schema(description = "The revision of the draft these texts are based on, as last read. Required: when "
                    + "the draft has another one by now, nothing is saved.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String revision,
            @Schema(description = "What changed against the version before, at most 500 characters.")
            @Nullable String changeNote,
            @Schema(description = "The texts, one per language.") @Nullable List<TextChange> texts) {
    }

    /**
     * The text of a draft in one language.
     *
     * @param language the language: {@code en}, {@code de}, {@code ja} or another BCP 47 language tag
     * @param title    the title, at most 120 characters
     * @param summary  a short summary, at most 600 characters, or {@code null}
     * @param body     the Markdown text
     */
    @Schema(description = "The text of a draft in one language.")
    public record TextChange(
            @Schema(description = "A BCP 47 language tag of at most 8 characters.", example = "de")
            @Nullable String language,
            @Schema(description = "The title, at most 120 characters.") @Nullable String title,
            @Schema(description = "A short summary, at most 600 characters.") @Nullable String summary,
            @Schema(description = "The text as Markdown.") @Nullable String body) {
    }

    /**
     * How to publish a draft.
     *
     * @param revision    the revision of the draft that was read and is to be published
     * @param reagree     whether everyone must agree again; {@code null} means yes
     * @param effectiveAt the day the version applies from, or {@code null}
     * @param makeCurrent whether the version becomes the current one; {@code null} means yes
     */
    @Schema(description = "How to publish a draft.")
    public record Publish(
            @Schema(description = "The revision of the draft that was read and is to be published. Required: when the "
                    + "draft has another one by now, nothing is published.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String revision,
            @Schema(description = "Whether everyone must agree again; default true. Off for a correction that "
                    + "changes nothing people agreed to: their agreements stay valid.") @Nullable Boolean reagree,
            @Schema(description = "The day the version applies from, a plain date in the years 1 to 9999. Shown with "
                    + "the version and nothing more: it delays neither reading nor agreeing.", example = "2026-12-01")
            @JsonFormat(lenient = OptBoolean.FALSE) @Nullable LocalDate effectiveAt,
            @Schema(description = "Whether it becomes the current version; default true.")
            @Nullable Boolean makeCurrent) {
    }

    /**
     * One reason a version cannot be published.
     *
     * @param code     the reason: {@code UNRESOLVED_PLACEHOLDER}, {@code FALLBACK_LANGUAGE_MISSING},
     *                 {@code EMPTY_TEXT}, {@code NO_TEXT} or {@code TOO_COMPLEX}
     * @param language the language it concerns, or {@code null} for the whole version
     * @param message  an English sentence for the administrator
     */
    @Schema(description = "One reason a version cannot be published.")
    public record PublishError(
            @Schema(description = "The reason.", allowableValues = {"UNRESOLVED_PLACEHOLDER",
                    "FALLBACK_LANGUAGE_MISSING", "EMPTY_TEXT", "NO_TEXT", "TOO_COMPLEX"}) @NotNull String code,
            @Schema(description = "The language it concerns; absent for the whole version.") @Nullable String language,
            @Schema(description = "An English sentence for the administrator.") @NotNull String message) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PublishError {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    /**
     * The templates Parison ships.
     *
     * @param templates the templates
     */
    @Schema(description = "The templates Parison ships.")
    public record TemplateCatalog(@NotNull @Unmodifiable List<TemplateSummary> templates) {

        /**
         * Copies the list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TemplateCatalog {
            templates = List.copyOf(templates);
        }
    }

    /**
     * A template without its text.
     *
     * @param id             the template's id
     * @param kind           the kind of document it is for
     * @param title          its English title
     * @param languages      the languages it is written in
     * @param notLegalAdvice always {@code true}: a template is no legal advice
     */
    @Schema(description = "A template without its text.")
    public record TemplateSummary(
            @Schema(description = "The id.", example = "privacy") @NotNull String id,
            @Schema(description = "The kind of document it is for.") @NotNull LegalDocumentKind kind,
            @Schema(description = "Its English title.", example = "Privacy policy") @NotNull String title,
            @Schema(description = "The languages it is written in.") @NotNull @Unmodifiable List<String> languages,
            @Schema(description = "Always true: a template is no legal advice and must be checked for the "
                    + "operator's situation and country.") boolean notLegalAdvice) {

        /**
         * Checks the values and copies the list.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TemplateSummary {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(title, "title");
            languages = List.copyOf(languages);
        }
    }

    /**
     * A template's text in one language.
     *
     * @param id             the template's id
     * @param kind           the kind of document it is for
     * @param language       the language of the text
     * @param title          the title
     * @param body           the Markdown text with placeholders such as {@code [[operator]]}
     * @param placeholders   the distinct placeholders in the text, in order of appearance, without brackets
     * @param notLegalAdvice always {@code true}
     */
    @Schema(description = "A template's text in one language.")
    public record TemplateText(
            @Schema(description = "The id.", example = "imprint") @NotNull String id,
            @Schema(description = "The kind of document it is for.") @NotNull LegalDocumentKind kind,
            @Schema(description = "The language of the text.", example = "ja") @NotNull String language,
            @Schema(description = "The title.") @NotNull String title,
            @Schema(description = "The text as Markdown. It starts with a notice that it is a template and no "
                    + "legal advice, and holds placeholders such as [[operator]] that block publishing until "
                    + "they are replaced.") @NotNull String body,
            @Schema(description = "The distinct placeholders, without brackets, in order of appearance.")
            @NotNull @Unmodifiable List<String> placeholders,
            @Schema(description = "Always true: a template is no legal advice.") boolean notLegalAdvice) {

        /**
         * Checks the values and copies the list.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TemplateText {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(body, "body");
            placeholders = List.copyOf(placeholders);
        }
    }

    /**
     * The settings of the legal area.
     *
     * @param gateTokens       whether API tokens and agents are refused too while their person must agree
     * @param securityContact  the operator's own security contact, or {@code null}
     * @param fallbackLanguage the language shown when a version lacks the reader's
     */
    @Schema(description = "The settings of the legal area. None has to be set.")
    public record Settings(
            @Schema(description = "Whether API tokens and agents are refused too while their person must agree to "
                    + "a new version. Off by default: they keep working, and the person agrees at the next sign-in "
                    + "in a browser.") boolean gateTokens,
            @Schema(description = "The contact for security questions about this server (an email address or an "
                    + "https address), besides Parison's own contact for vulnerabilities in the software; absent if "
                    + "not set.", example = "security@example.com") @Nullable String securityContact,
            @Schema(description = "The language shown when a version lacks the reader's; it must be present to "
                    + "publish.", example = "en") @NotNull String fallbackLanguage) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if {@code fallbackLanguage} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Settings {
            Objects.requireNonNull(fallbackLanguage, "fallbackLanguage");
        }
    }

    /**
     * A change of the settings of the legal area; absent values stay.
     *
     * @param gateTokens       whether API tokens and agents are gated, or {@code null}
     * @param securityContact  the new contact, an empty text to remove it, or {@code null}
     * @param fallbackLanguage the new fallback language, or {@code null}
     */
    @Schema(description = "A change of the settings of the legal area; absent values stay.")
    public record SettingsChange(
            @Schema(description = "Whether API tokens and agents are refused too.") @Nullable Boolean gateTokens,
            @Schema(description = "An email address or an https address; an empty text removes it.")
            @Nullable String securityContact,
            @Schema(description = "A BCP 47 language tag of at most 8 characters.") @Nullable String fallbackLanguage) {
    }

    /**
     * The facts about how agents process data on this server, for the operator's disclosure.
     *
     * @param agentsEnabled          whether agents may connect at all
     * @param connectionKeysAllowed  whether people may create connection keys for agents
     * @param dynamicRegistration    whether agent programs may register themselves
     * @param modes                  the ways a project can let agents change content, loosest first
     * @param keyLifetime            how long a connection key lives, as an ISO-8601 duration
     * @param unusedExpiry           after how long without use a connection ends, as an ISO-8601 duration
     * @param callsPerMinute         the calls an agent may make per minute
     * @param writesPerHour          the writes an agent may make per hour
     * @param resultCharacters       the most characters one answer to an agent carries
     * @param callLog                always {@code true}: every call of an agent is logged for its person
     */
    @Schema(description = "How agents process data on this server, from its settings. Content an agent reads goes "
            + "to the agent's provider, which the person chose and the operator does not control.")
    public record AgentFacts(
            @Schema(description = "Whether agents may connect at all.") boolean agentsEnabled,
            @Schema(description = "Whether people may create connection keys for agents.")
            boolean connectionKeysAllowed,
            @Schema(description = "Whether agent programs may register themselves.") boolean dynamicRegistration,
            @Schema(description = "The ways a project can let agents change content, loosest first; each project "
                    + "chooses.") @NotNull @Unmodifiable List<String> modes,
            @Schema(description = "How long a connection key lives.", example = "P30D") @NotNull String keyLifetime,
            @Schema(description = "After how long without use a connection ends.", example = "P90D")
            @NotNull String unusedExpiry,
            @Schema(description = "The calls an agent may make per minute.", example = "60") int callsPerMinute,
            @Schema(description = "The writes an agent may make per hour.", example = "200") int writesPerHour,
            @Schema(description = "The most characters one answer to an agent carries.", example = "20000")
            int resultCharacters,
            @Schema(description = "Always true: every call of an agent is logged and its person can read the log "
                    + "and end the connection.") boolean callLog) {

        /**
         * Checks the values and copies the list.
         *
         * @throws NullPointerException if a required value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AgentFacts {
            modes = List.copyOf(modes);
            Objects.requireNonNull(keyLifetime, "keyLifetime");
            Objects.requireNonNull(unusedExpiry, "unusedExpiry");
        }
    }
}
