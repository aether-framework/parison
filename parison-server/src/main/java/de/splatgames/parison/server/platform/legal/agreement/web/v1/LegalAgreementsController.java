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
package de.splatgames.parison.server.platform.legal.agreement.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.legal.agreement.dto.AgreementViews;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalAgreements;
import de.splatgames.parison.server.platform.legal.document.service.LegalSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets a signed-in person see what they still have to agree to, agree, and see what they agreed to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalAgreements
 */
@Tag(name = "Legal", description = "The operator's legal documents, the agreements to them, and the facts and "
        + "notices a privacy policy relies on.")
@RestController
@RequestMapping(path = "/api/v1/legal/agreements", produces = MediaType.APPLICATION_JSON_VALUE)
public class LegalAgreementsController {

    /**
     * The agreements.
     */
    @NotNull
    private final LegalAgreements agreements;

    /**
     * The legal settings, for the fallback language.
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
     * @param agreements  the agreements
     * @param settings    the legal settings, for the fallback language
     * @param currentUser the signed-in person
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalAgreementsController(@NotNull final LegalAgreements agreements, @NotNull final LegalSettings settings,
                                     @NotNull final CurrentUser currentUser) {
        this.agreements = Objects.requireNonNull(agreements, "agreements");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns every agreement of the signed-in person.
     *
     * @return the agreements
     */
    @NotNull
    @Operation(summary = "Returns my agreements", description = "Every agreement the signed-in person gave, newest "
            + "first, with the language and the hash of the text they read and whether it still counts for the "
            + "document's current version.")
    @ApiResponse(responseCode = "200", description = "The agreements.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public AgreementViews.Mine mine() {
        return this.agreements.mine(this.currentUser.require());
    }

    /**
     * Returns what the signed-in person still has to agree to.
     *
     * @param language the language to show, or {@code null} for the fallback language
     * @return the versions with their texts
     */
    @NotNull
    @Operation(summary = "Returns what I still have to agree to", description = "The current versions of the "
            + "documents that need agreement and that the signed-in person has not agreed to in their agreement "
            + "round, with the text to show and its sha256. Empty when nothing is asked, also on a server without "
            + "legal documents. While it is not empty, a browser session is refused outside the legal, sign-in and "
            + "session endpoints with urn:parison:problem:legal-agreement-required.")
    @ApiResponse(responseCode = "200", description = "The versions; empty when nothing is asked.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/pending")
    public AgreementViews.PendingList pending(
            @Parameter(description = "The language to show, such as en, de or ja.")
            @Nullable @RequestParam(name = "language", required = false) final String language) {
        return new AgreementViews.PendingList(this.agreements.pending(this.currentUser.require(),
                language == null || language.isBlank() ? this.settings.fallbackLanguage() : language.strip()));
    }

    /**
     * Records agreements of the signed-in person.
     *
     * @param body the versions with the hash of the text shown
     * @return every agreement of the person afterwards
     */
    @NotNull
    @Operation(summary = "Agrees to versions of legal documents", description = "Each entry names the document, the "
            + "label of the version shown and the sha256 it was shown with. All are recorded or none. An entry that "
            + "names a version which is no longer current, or a hash the current version does not have, records "
            + "nothing: the answer is 409 with urn:parison:problem:legal-stale and the property current, a list of "
            + "{slug, label}; read the new text and agree again. Agreeing twice to the same version records it once. "
            + "Only the person agrees, in a browser session; API tokens and agents are refused. "
            + "Logged in the security log.")
    @ApiResponse(responseCode = "200", description = "Every agreement of the person afterwards.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in, or the account was disabled or deleted "
            + "since it signed in; nothing is recorded.")
    @ApiResponse(responseCode = "403", description = "The request comes from an API token or an agent "
            + "instead of a browser session, or the account is not active.")
    @ApiResponse(responseCode = "404", description = "A document is missing or has no current version.")
    @ApiResponse(responseCode = "409", description = "A text changed since it was shown "
            + "(urn:parison:problem:legal-stale).")
    @ApiResponse(responseCode = "422", description = "The request names no version, a document twice, or misses a "
            + "value.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public AgreementViews.Mine accept(@NotNull @RequestBody final AgreementViews.Accept body) {
        return this.agreements.accept(this.currentUser.require(), body);
    }
}
