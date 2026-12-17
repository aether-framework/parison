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
package de.splatgames.parison.server.platform.legal.overview.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalAgreements;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalGate;
import de.splatgames.parison.server.platform.legal.document.service.LegalAgentFacts;
import de.splatgames.parison.server.platform.legal.document.service.LegalDocuments;
import de.splatgames.parison.server.platform.legal.document.service.LegalSettings;
import de.splatgames.parison.server.platform.legal.notice.service.LegalNotices;
import de.splatgames.parison.server.platform.legal.overview.dto.LegalOverview;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Answers the legal index of the server, the entry point of its legal pages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Legal", description = "The operator's legal documents, the agreements to them, and the facts and "
        + "notices a privacy policy relies on.")
@RestController
@RequestMapping(path = "/api/v1/legal", produces = MediaType.APPLICATION_JSON_VALUE)
public class LegalOverviewController {

    /**
     * The documents.
     */
    @NotNull
    private final LegalDocuments documents;

    /**
     * The agreements.
     */
    @NotNull
    private final LegalAgreements agreements;

    /**
     * The legal settings.
     */
    @NotNull
    private final LegalSettings settings;

    /**
     * The agent facts.
     */
    @NotNull
    private final LegalAgentFacts agentFacts;

    /**
     * The third-party notices.
     */
    @NotNull
    private final LegalNotices notices;

    /**
     * The signed-in person.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param documents   the documents
     * @param agreements  the agreements
     * @param settings    the legal settings
     * @param agentFacts  the agent facts
     * @param notices     the third-party notices
     * @param currentUser the signed-in person
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalOverviewController(@NotNull final LegalDocuments documents,
                                   @NotNull final LegalAgreements agreements,
                                   @NotNull final LegalSettings settings,
                                   @NotNull final LegalAgentFacts agentFacts,
                                   @NotNull final LegalNotices notices,
                                   @NotNull final CurrentUser currentUser) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.agreements = Objects.requireNonNull(agreements, "agreements");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.agentFacts = Objects.requireNonNull(agentFacts, "agentFacts");
        this.notices = Objects.requireNonNull(notices, "notices");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the legal index.
     *
     * @param language the reader's language, or {@code null} for the fallback language
     * @return the index
     */
    @NotNull
    @Operation(summary = "Returns the legal index of the server", description = "The documents with a current "
            + "version (only public ones when nobody is signed in), how many third-party notices there are, the "
            + "operator's security contact next to Parison's own, whether agents may connect, and for a signed-in "
            + "person how many versions they still have to agree to. On a server without legal documents the list "
            + "is empty and pendingCount is 0. Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "The index.")
    @GetMapping
    public LegalOverview overview(
            @Parameter(description = "The reader's language, such as en, de or ja.")
            @Nullable @RequestParam(name = "language", required = false) final String language) {
        final String chosen = language == null || language.isBlank()
                ? this.settings.fallbackLanguage() : language.strip();
        final boolean signedIn = LegalGate.channel(SecurityContextHolder.getContext().getAuthentication())
                != LegalGate.Channel.NONE;
        final int pending = signedIn ? this.agreements.pending(this.currentUser.require(), chosen).size() : 0;
        return new LegalOverview(this.documents.index(signedIn, chosen), this.notices.overview().counts(),
                this.settings.securityContact().orElse(null), this.notices.security(null).contact(),
                this.agentFacts.facts().agentsEnabled(), signedIn, pending);
    }
}
