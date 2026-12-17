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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.legal.agreement.dto.AgreementViews;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalAgreements;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators see who agreed to a version of a legal document and who has not, and export it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalAgreements
 */
@Tag(name = "Legal administration", description = "Writing, publishing and arranging the operator's legal documents, "
        + "the templates and the settings of the legal area. For administrators only.")
@RestController
@RequestMapping("/api/v1/server/legal/documents/{slug}/agreements")
public class LegalAgreementAdministrationController {

    /**
     * The agreements.
     */
    @NotNull
    private final LegalAgreements agreements;

    /**
     * The signed-in person.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param agreements  the agreements
     * @param currentUser the signed-in person
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalAgreementAdministrationController(@NotNull final LegalAgreements agreements,
                                                  @NotNull final CurrentUser currentUser) {
        this.agreements = Objects.requireNonNull(agreements, "agreements");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns who agreed to a version and who has not, as JSON or CSV.
     *
     * @param slug   the document's slug
     * @param label  the version's label, or {@code null} for the current version
     * @param format {@code json} or {@code csv}
     * @return the lists, or the CSV text
     */
    @NotNull
    @Operation(summary = "Returns who agreed to a version of a legal document", description = "agreed lists the "
            + "people whose agreement counts for the version, with the version they agreed to (an earlier one of "
            + "the same agreement round counts), the language and the hash of what they read; pending lists the "
            + "active people without one. With format=csv the answer is a CSV file of the agreed list for the "
            + "operator's records; cells a spreadsheet would read as a formula start with an apostrophe.")
    @ApiResponse(responseCode = "200", description = "The lists, or the CSV file.", content = {
        @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = AgreementViews.DocumentAgreements.class)),
        @Content(mediaType = "text/csv", schema = @Schema(type = "string"))})
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The user is no active administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such document or published version.")
    @ApiResponse(responseCode = "422", description = "The format is neither json nor csv.")
    @GetMapping(produces = {MediaType.APPLICATION_JSON_VALUE, "text/csv"})
    public ResponseEntity<?> agreements(
            @Parameter(description = "The document's slug.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The version's label; absent for the current version.")
            @Nullable @RequestParam(name = "label", required = false) final String label,
            @Parameter(description = "json (the default) or csv.")
            @Nullable @RequestParam(name = "format", required = false) final String format) {
        if (format == null || "json".equals(format)) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(this.agreements.who(this.currentUser.require(), slug, label));
        }
        if (!"csv".equals(format)) {
            throw ApiException.invalid("The format is json or csv");
        }
        final String csv = this.agreements.csv(this.currentUser.require(), slug, label);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"agreements-" + slug + ".csv\"")
                .body(csv);
    }
}
