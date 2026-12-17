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

import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.legal.document.service.LegalAgentFacts;
import de.splatgames.parison.server.platform.legal.document.service.LegalDocuments;
import de.splatgames.parison.server.platform.legal.document.service.LegalSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets everyone read the operator's published legal documents and the facts about how agents process data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalDocuments
 */
@Tag(name = "Legal", description = "The operator's legal documents, the agreements to them, and the facts and "
        + "notices a privacy policy relies on.")
@RestController
@RequestMapping(path = "/api/v1/legal", produces = MediaType.APPLICATION_JSON_VALUE)
public class LegalDocumentsController {

    /**
     * The documents.
     */
    @NotNull
    private final LegalDocuments documents;

    /**
     * The legal settings, for the fallback language.
     */
    @NotNull
    private final LegalSettings settings;

    /**
     * The agent facts.
     */
    @NotNull
    private final LegalAgentFacts agentFacts;

    /**
     * Creates the controller.
     *
     * @param documents  the documents
     * @param settings   the legal settings, for the fallback language
     * @param agentFacts the agent facts
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalDocumentsController(@NotNull final LegalDocuments documents, @NotNull final LegalSettings settings,
                                    @NotNull final LegalAgentFacts agentFacts) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.agentFacts = Objects.requireNonNull(agentFacts, "agentFacts");
    }

    /**
     * Reads the current version of a document.
     *
     * @param slug     the document's slug
     * @param language the reader's language, or {@code null} for the fallback language
     * @return the text
     */
    @NotNull
    @Operation(summary = "Reads the current version of a legal document", description = "Answers the text in the "
            + "language asked for if the version has it, otherwise in the server's fallback language, otherwise in "
            + "the first language it has; the field language says which. The sha256 is what an agreement sends "
            + "back. A document that is not public reads only for people who are signed in. Needs no "
            + "authentication for a public document.")
    @ApiResponse(responseCode = "200", description = "The text.")
    @ApiResponse(responseCode = "404", description = "There is no such document, it has no current version yet, or "
            + "it is not public and nobody is signed in.")
    @GetMapping("/documents/{slug}")
    public LegalDocumentViews.DocumentText current(
            @Parameter(description = "The document's slug.", example = "privacy") @NotNull @PathVariable("slug")
            final String slug,
            @Parameter(description = "The reader's language, such as en, de or ja.")
            @Nullable @RequestParam(name = "language", required = false) final String language) {
        return this.documents.read(slug, null, this.language(language), signedIn());
    }

    /**
     * Reads a published version of a document.
     *
     * @param slug     the document's slug
     * @param label    the version's label
     * @param language the reader's language, or {@code null} for the fallback language
     * @return the text
     */
    @NotNull
    @Operation(summary = "Reads a published version of a legal document", description = "Every version "
            + "that was ever current stays readable, so a person can see what they agreed to; current says whether it "
            + "is the current one. The label current names the current version. Drafts and versions that were never "
            + "current are not readable here. Needs no authentication for a public document.")
    @ApiResponse(responseCode = "200", description = "The text.")
    @ApiResponse(responseCode = "404", description = "There is no such document, the version was never current, or the "
            + "document is not public and nobody is signed in.")
    @GetMapping("/documents/{slug}/versions/{label}")
    public LegalDocumentViews.DocumentText version(
            @Parameter(description = "The document's slug.", example = "terms") @NotNull @PathVariable("slug")
            final String slug,
            @Parameter(description = "The version's label.", example = "2026-12") @NotNull @PathVariable("label")
            final String label,
            @Parameter(description = "The reader's language, such as en, de or ja.")
            @Nullable @RequestParam(name = "language", required = false) final String language) {
        return this.documents.read(slug, label, this.language(language), signedIn());
    }

    /**
     * Returns the facts about how agents process data on this server.
     *
     * @return the facts
     */
    @NotNull
    @Operation(summary = "Returns how agents process data on this server", description = "Read from the server's "
            + "settings as they stand now: whether agents may connect, how a project lets them change content, how "
            + "long a connection key lives, the rate limits and that every call is logged for its person. An "
            + "operator's privacy policy states these facts; a reader can check them here. Needs no "
            + "authentication.")
    @ApiResponse(responseCode = "200", description = "The facts.")
    @GetMapping("/agents")
    public LegalDocumentViews.AgentFacts agents() {
        return this.agentFacts.facts();
    }

    /**
     * Picks the language to read in.
     *
     * @param language the language asked for, or {@code null}
     * @return the language
     */
    @NotNull
    private String language(@Nullable final String language) {
        return language == null || language.isBlank() ? this.settings.fallbackLanguage() : language.strip();
    }

    /**
     * Tells whether someone is signed in.
     *
     * @return {@code true} for a session, an API token or an agent
     */
    private static boolean signedIn() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
