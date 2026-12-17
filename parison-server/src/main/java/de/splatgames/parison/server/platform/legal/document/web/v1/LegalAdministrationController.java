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
package de.splatgames.parison.server.platform.legal.document.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.legal.document.service.LegalDocuments;
import de.splatgames.parison.server.platform.legal.document.service.LegalSettings;
import de.splatgames.parison.server.platform.legal.document.service.LegalTemplates;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators write, publish and arrange the legal documents, start from a template and change the
 * settings of the legal area.
 *
 * <p>These endpoints stay open to an administrator who has not agreed to a current version, so a wrong publish never
 * locks the administration out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalDocuments
 */
@Tag(name = "Legal administration", description = "Writing, publishing and arranging the operator's legal documents, "
        + "the templates and the settings of the legal area. For administrators only.")
@RestController
@RequestMapping(path = "/api/v1/server/legal", produces = MediaType.APPLICATION_JSON_VALUE)
public class LegalAdministrationController {

    /**
     * The answer to a request of someone who is no administrator.
     */
    private static final String NOT_ADMINISTRATOR = "The user is no active administrator.";

    /**
     * The answer to a sensitive change by someone who is no administrator or has not proved who they are recently.
     */
    private static final String SENSITIVE = "The user is no active administrator, the request carries an API token, or "
            + "the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).";

    /**
     * The documents.
     */
    @NotNull
    private final LegalDocuments documents;

    /**
     * The templates.
     */
    @NotNull
    private final LegalTemplates templates;

    /**
     * The settings.
     */
    @NotNull
    private final LegalSettings settings;

    /**
     * The signed-in person.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param documents   the documents
     * @param templates   the templates
     * @param settings    the settings
     * @param currentUser the signed-in person
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalAdministrationController(@NotNull final LegalDocuments documents,
                                         @NotNull final LegalTemplates templates,
                                         @NotNull final LegalSettings settings,
                                         @NotNull final CurrentUser currentUser) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.templates = Objects.requireNonNull(templates, "templates");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists every document.
     *
     * @return the documents
     */
    @NotNull
    @Operation(summary = "Lists every legal document", description = "Every document with all its versions, drafts "
            + "included, and their texts, in the order of the documents.")
    @ApiResponse(responseCode = "200", description = "The documents.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @GetMapping("/documents")
    public LegalDocumentViews.DocumentList list() {
        return this.documents.list(this.currentUser.require());
    }

    /**
     * Creates a document.
     *
     * @param body the new document
     * @return the document, with its address
     */
    @NotNull
    @Operation(summary = "Creates a legal document", description = "A document starts without versions; nobody is "
            + "asked anything until a version of it is published and current.")
    @ApiResponse(responseCode = "201", description = "The document.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @ApiResponse(responseCode = "409", description = "The slug is taken.")
    @ApiResponse(responseCode = "422", description = "The slug or the kind breaks a rule.")
    @PostMapping(path = "/documents", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LegalDocumentViews.AdminDocument> create(
            @NotNull @RequestBody final LegalDocumentViews.NewDocument body) {
        final LegalDocumentViews.AdminDocument created = this.documents.create(this.currentUser.require(), body);
        return ResponseEntity.created(URI.create("/api/v1/server/legal/documents/" + created.slug())).body(created);
    }

    /**
     * Returns one document.
     *
     * @param slug the slug
     * @return the document
     */
    @NotNull
    @Operation(summary = "Returns a legal document", description = "The document with all its versions and texts.")
    @ApiResponse(responseCode = "200", description = "The document.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @ApiResponse(responseCode = "404", description = "There is no such document.")
    @GetMapping("/documents/{slug}")
    public LegalDocumentViews.AdminDocument document(
            @Parameter(description = "The slug.") @NotNull @PathVariable("slug") final String slug) {
        return this.documents.get(this.currentUser.require(), slug);
    }

    /**
     * Changes a document.
     *
     * @param slug the slug
     * @param body the change
     * @return the document
     */
    @NotNull
    @Operation(summary = "Changes a legal document", description = "Absent values stay. Switching needsAgreement off "
            + "ends the agreement step for the document at once; switching it on asks everyone who has not agreed "
            + "to the current version's round. Logged in the security log.")
    @ApiResponse(responseCode = "200", description = "The document.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = SENSITIVE)
    @ApiResponse(responseCode = "404", description = "There is no such document.")
    @PatchMapping(path = "/documents/{slug}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LegalDocumentViews.AdminDocument change(
            @Parameter(description = "The slug.") @NotNull @PathVariable("slug") final String slug,
            @NotNull @RequestBody final LegalDocumentViews.DocumentChange body) {
        return this.documents.change(this.currentUser.require(), slug, body);
    }

    /**
     * Deletes a document that was never published.
     *
     * @param slug      the slug
     * @param revisions the revision of every draft that was seen, or {@code null} for none
     * @return no content
     */
    @NotNull
    @Operation(summary = "Deletes a legal document that was never published", description = "Its drafts go with it, so "
            + "the request names the revision of each of them. A document with a published version stays, because "
            + "people agreed to it; switch off its agreement or its public reading instead. Logged in the security "
            + "log.")
    @ApiResponse(responseCode = "204", description = "The document is deleted.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = SENSITIVE)
    @ApiResponse(responseCode = "404", description = "There is no such document.")
    @ApiResponse(responseCode = "409", description = "A version of the document was published, or its drafts are not "
            + "exactly the ones named (urn:parison:problem:legal-draft-stale): nothing is deleted, and in the second "
            + "case the member currentDocument is the document as it is now.")
    @DeleteMapping("/documents/{slug}")
    public ResponseEntity<Void> delete(
            @Parameter(description = "The slug.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The revision of a draft of the document as last read; repeat it for every "
                    + "draft, and leave it out when the document had none. A document with another draft, or with one "
                    + "in another revision, is not deleted.")
            @Nullable @RequestParam(name = "revision", required = false) final List<String> revisions) {
        this.documents.delete(this.currentUser.require(), slug,
                revisions == null ? Set.of() : new HashSet<>(revisions));
        return ResponseEntity.noContent().build();
    }

    /**
     * Creates a draft.
     *
     * @param slug the document's slug
     * @param body the new draft
     * @return the draft, with its address
     */
    @NotNull
    @Operation(summary = "Creates a draft of a legal document", description = "Empty, with the texts of a version "
            + "(copyFrom, or current for the current one), or with a template's texts in every language it has. "
            + "The label is the operator's own: a date, a number or any short text.")
    @ApiResponse(responseCode = "201", description = "The draft.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @ApiResponse(responseCode = "404", description = "The document, the version to copy or the template is missing.")
    @ApiResponse(responseCode = "409", description = "The document has a version with that label.")
    @ApiResponse(responseCode = "422", description = "The label breaks a rule.")
    @PostMapping(path = "/documents/{slug}/versions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LegalDocumentViews.AdminVersion> createDraft(
            @Parameter(description = "The document's slug.") @NotNull @PathVariable("slug") final String slug,
            @NotNull @RequestBody final LegalDocumentViews.NewDraft body) {
        final LegalDocumentViews.AdminVersion created = this.documents.createDraft(this.currentUser.require(), slug,
                body);
        return ResponseEntity.created(URI.create("/api/v1/server/legal/documents/" + slug + "/versions/"
                + URLEncoder.encode(created.label(), StandardCharsets.UTF_8)
                .replace("+", "%20"))).body(created);
    }

    /**
     * Replaces the texts of a draft.
     *
     * @param slug  the document's slug
     * @param label the draft's label
     * @param body  the texts
     * @return the draft
     */
    @NotNull
    @Operation(summary = "Saves the texts of a draft", description = "The texts replace all texts of the draft; a "
            + "language left out is removed. An empty text or a placeholder may be saved; publishing refuses them. The "
            + "revision says which state of the draft the texts are based on, so two people never overwrite each "
            + "other; the answer holds the new one.")
    @ApiResponse(responseCode = "200", description = "The draft.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @ApiResponse(responseCode = "404", description = "There is no such document or version.")
    @ApiResponse(responseCode = "409", description = "The draft was changed or published since the revision "
            + "named was read (urn:parison:problem:legal-draft-stale): nothing is saved, and the member current is the "
            + "version as it is now.")
    @ApiResponse(responseCode = "413", description = "A text is longer than 200,000 characters.")
    @ApiResponse(responseCode = "422", description = "A language, title or summary breaks a rule, a text holds a "
            + "character that cannot be stored, or the revision is missing.")
    @PutMapping(path = "/documents/{slug}/versions/{label}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LegalDocumentViews.AdminVersion saveDraft(
            @Parameter(description = "The document's slug.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The draft's label.") @NotNull @PathVariable("label") final String label,
            @NotNull @RequestBody final LegalDocumentViews.DraftChange body) {
        return this.documents.saveDraft(this.currentUser.require(), slug, label, body);
    }

    /**
     * Deletes a draft.
     *
     * @param slug     the document's slug
     * @param label    the draft's label
     * @param revision the revision of the draft that was seen
     * @return no content
     */
    @NotNull
    @Operation(summary = "Deletes a draft", description = "A published version is never deleted. Logged in the "
            + "security log.")
    @ApiResponse(responseCode = "204", description = "The draft is deleted.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = SENSITIVE)
    @ApiResponse(responseCode = "404", description = "There is no such document or version.")
    @ApiResponse(responseCode = "409", description = "The draft was changed or published since the revision "
            + "named was read (urn:parison:problem:legal-draft-stale): nothing is deleted, and the member current is "
            + "the version as it is now.")
    @ApiResponse(responseCode = "422", description = "The revision is missing.")
    @DeleteMapping("/documents/{slug}/versions/{label}")
    public ResponseEntity<Void> deleteDraft(
            @Parameter(description = "The document's slug.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The draft's label.") @NotNull @PathVariable("label") final String label,
            @Parameter(description = "The revision of the draft as last read. Required: a draft that has another one "
                    + "by now is not deleted.", required = true)
            @Nullable @RequestParam(name = "revision", required = false) final String revision) {
        this.documents.deleteDraft(this.currentUser.require(), slug, label, revision);
        return ResponseEntity.noContent().build();
    }

    /**
     * Publishes a draft.
     *
     * @param slug  the document's slug
     * @param label the draft's label
     * @param body  how to publish it
     * @return the published version
     */
    @NotNull
    @Operation(summary = "Publishes a draft", description = "From then on its texts never change. With reagree "
            + "(the default) everyone has to agree again once it is current; without it, agreements to the version "
            + "before stay valid, for a correction that changes nothing people agreed to. With makeCurrent (the "
            + "default) it becomes the current version at once. effectiveAt is shown with the version and delays "
            + "nothing. Until a version was current only administrators read it. A draft with an empty text, a text "
            + "too deeply nested for a browser to show, a placeholder left from a template or no text in the fallback "
            + "language is refused with every reason at once in the property errors. Logged in the security log.")
    @ApiResponse(responseCode = "200", description = "The published version.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = SENSITIVE)
    @ApiResponse(responseCode = "404", description = "There is no such document or version.")
    @ApiResponse(responseCode = "409", description = "The draft was changed or published since the revision "
            + "named was read (urn:parison:problem:legal-draft-stale): nothing is published, and the member current is "
            + "the version as it is now.")
    @ApiResponse(responseCode = "422", description = "The draft cannot be published "
            + "(urn:parison:problem:legal-publish-invalid); the property errors lists every reason as "
            + "{code, language, message}. Also without a revision.")
    @PostMapping(path = "/documents/{slug}/versions/{label}/publish", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LegalDocumentViews.AdminVersion publish(
            @Parameter(description = "The document's slug.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The draft's label.") @NotNull @PathVariable("label") final String label,
            @NotNull @RequestBody final LegalDocumentViews.Publish body) {
        return this.documents.publish(this.currentUser.require(), slug, label, body);
    }

    /**
     * Makes a published version the current one.
     *
     * @param slug  the document's slug
     * @param label the version's label
     * @return the document
     */
    @NotNull
    @Operation(summary = "Makes a published version the current one", description = "For a version published "
            + "without becoming current, or to go back to an earlier one. An agreement counts for it when it was "
            + "given to a version of the same or a later agreement round. Logged in the security log.")
    @ApiResponse(responseCode = "200", description = "The document.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = SENSITIVE)
    @ApiResponse(responseCode = "404", description = "There is no such document or published version.")
    @PostMapping("/documents/{slug}/versions/{label}/current")
    public LegalDocumentViews.AdminDocument makeCurrent(
            @Parameter(description = "The document's slug.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The version's label.") @NotNull @PathVariable("label") final String label) {
        return this.documents.makeCurrent(this.currentUser.require(), slug, label);
    }

    /**
     * Lists the templates.
     *
     * @return the templates
     */
    @NotNull
    @Operation(summary = "Lists the templates", description = "Parison ships templates for a privacy policy, terms of "
            + "use and an imprint in English, German and Japanese. A template is no legal advice: it is a starting "
            + "point the operator checks for their situation and country.")
    @ApiResponse(responseCode = "200", description = "The templates.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @GetMapping("/templates")
    public LegalDocumentViews.TemplateCatalog templates() {
        LegalDocuments.requireAdministrator(this.currentUser.require());
        return this.templates.catalog();
    }

    /**
     * Returns a template's text.
     *
     * @param id       the template's id
     * @param language the language, or {@code null} for English
     * @return the text
     */
    @NotNull
    @Operation(summary = "Returns a template's text", description = "In the language asked for, English if the "
            + "template lacks it, with the placeholders it holds.")
    @ApiResponse(responseCode = "200", description = "The text.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @ApiResponse(responseCode = "404", description = "There is no such template.")
    @GetMapping("/templates/{id}")
    public LegalDocumentViews.TemplateText template(
            @Parameter(description = "The template's id.", example = "privacy")
            @NotNull @PathVariable("id") final String id,
            @Parameter(description = "The language: en, de or ja.")
            @Nullable @RequestParam(name = "language", required = false) final String language) {
        LegalDocuments.requireAdministrator(this.currentUser.require());
        return this.templates.text(id, language == null ? "en" : language);
    }

    /**
     * Returns the settings of the legal area.
     *
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Returns the settings of the legal area", description = "Whether API tokens and agents are "
            + "gated too, the operator's security contact and the fallback language of the documents.")
    @ApiResponse(responseCode = "200", description = "The settings.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = NOT_ADMINISTRATOR)
    @GetMapping("/settings")
    public LegalDocumentViews.Settings settings() {
        return this.settings.view(this.currentUser.require());
    }

    /**
     * Changes the settings of the legal area.
     *
     * @param body the change
     * @return the settings after the change
     */
    @NotNull
    @Operation(summary = "Changes the settings of the legal area", description = "Absent values stay. The operator's "
            + "security contact is published next to Parison's own contact for vulnerabilities in the software, "
            + "which always stays. Every setting that changes is in the security log.")
    @ApiResponse(responseCode = "200", description = "The settings after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = SENSITIVE)
    @ApiResponse(responseCode = "422", description = "A value breaks a rule.")
    @PatchMapping(path = "/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
    public LegalDocumentViews.Settings changeSettings(
            @NotNull @RequestBody final LegalDocumentViews.SettingsChange body) {
        return this.settings.change(this.currentUser.require(), body);
    }
}
