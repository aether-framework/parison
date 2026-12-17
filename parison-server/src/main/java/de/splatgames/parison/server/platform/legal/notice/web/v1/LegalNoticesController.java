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
package de.splatgames.parison.server.platform.legal.notice.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.legal.notice.dto.LicenseText;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticeText;
import de.splatgames.parison.server.platform.legal.notice.dto.NoticesOverview;
import de.splatgames.parison.server.platform.legal.notice.dto.ParisonNotices;
import de.splatgames.parison.server.platform.legal.notice.dto.SecurityInformation;
import de.splatgames.parison.server.platform.legal.notice.service.LegalNotices;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the legal notices below {@code /api/v1/legal}: the notices of the third-party software Parison ships, its
 * license and notice texts, Parison's own notices and how to report a vulnerability.
 *
 * <p>Every endpoint is readable without signing in, so the notices reach anyone who can reach the server, the sign-in
 * page included. The answers come from the bundle the build wrote into the server jar and change only with a new
 * build.
 *
 * <p>The controller is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LegalNotices
 */
@Tag(name = "Legal notices", description = "The notices of the software Parison ships and Parison's own notices. "
        + "Readable without signing in.")
@RestController
@RequestMapping(path = "/api/v1/legal", produces = MediaType.APPLICATION_JSON_VALUE)
public class LegalNoticesController {

    /**
     * The legal notices.
     */
    @NotNull
    private final LegalNotices notices;

    /**
     * Creates the controller.
     *
     * @param notices the legal notices
     * @throws NullPointerException if {@code notices} is {@code null}
     */
    public LegalNoticesController(@NotNull final LegalNotices notices) {
        this.notices = Objects.requireNonNull(notices, "notices");
    }

    /**
     * Returns the notices of the third-party software without the texts.
     *
     * @return every component with its licenses and the keys of its texts
     */
    @NotNull
    @Operation(
            summary = "Lists the third-party software Parison ships",
            description = "Returns every Java library on the server's class path, every npm package in the browser "
                    + "bundle and every font, each with its version, home page, declared license, the license "
                    + "Parison uses it under (and the reason when the component offers a choice), its copyright "
                    + "lines and the keys of its license and notice texts. The texts are loaded one at a time by "
                    + "key. Equal texts are listed once. Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "The notices without the texts.")
    @GetMapping("/notices")
    public NoticesOverview overview() {
        return this.notices.overview();
    }

    /**
     * Returns one license text.
     *
     * @param key the key of the text
     * @return the text and the components that carry it
     * @throws ApiException 404 if no license text has the key
     */
    @NotNull
    @Operation(
            summary = "Returns one license text",
            description = "Returns the full text of a license, the SPDX ids it is the text of, whether a component "
                    + "ships it or it is the canonical text from the SPDX License List (with its source), and the "
                    + "components that carry it. Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "The license text.")
    @ApiResponse(responseCode = "404", description = "No license text has this key.")
    @GetMapping("/notices/licenses/{key}")
    public LicenseText license(
            @Parameter(description = "The key of the text, as the overview lists it.",
                    example = "license-36382f506e9370d9")
            @PathVariable("key") @NotNull final String key) {
        return this.notices.license(key)
                .orElseThrow(() -> ApiException.notFound("No license text has the key " + key + "."));
    }

    /**
     * Returns one notice text.
     *
     * @param key the key of the text
     * @return the text and the components that carry it
     * @throws ApiException 404 if no notice text has the key
     */
    @NotNull
    @Operation(
            summary = "Returns one notice text",
            description = "Returns the full text of a notice file, such as the NOTICE file Apache-licensed "
                    + "software must pass on, and the components that carry it. Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "The notice text.")
    @ApiResponse(responseCode = "404", description = "No notice text has this key.")
    @GetMapping("/notices/notices/{key}")
    public NoticeText notice(
            @Parameter(description = "The key of the text, as the overview lists it.",
                    example = "notice-0d2f4c6a8e1b3d5f")
            @PathVariable("key") @NotNull final String key) {
        return this.notices.notice(key)
                .orElseThrow(() -> ApiException.notFound("No notice text has the key " + key + "."));
    }

    /**
     * Returns Parison's own notices.
     *
     * @param language the requested language, absent for English
     * @return the notices in that language, or in English
     */
    @NotNull
    @Operation(
            summary = "Returns Parison's own notices",
            description = "Returns Parison's license and NOTICE file, its copyright, the version of the running "
                    + "server, who publishes it, that these notices cover the original software as Splatgames.de "
                    + "Software publishes it while whoever distributes a modified version is responsible for its "
                    + "notices, who made its artwork, and its trademark statements. The texts are fixed by the "
                    + "publisher and written in English, German and Japanese. Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "Parison's notices.")
    @GetMapping("/parison")
    public ParisonNotices parison(
            @Parameter(description = "The language of the texts: `en`, `de` or `ja`, or a tag such as `de-DE`. "
                    + "Any other language, or none, gets English.", example = "de")
            @RequestParam(name = "language", required = false) @Nullable final String language) {
        return this.notices.parison(language);
    }

    /**
     * Returns how to report a vulnerability in Parison.
     *
     * @param language the requested language, absent for English
     * @return the security contact, the running version and how to report, in that language or in English
     */
    @NotNull
    @Operation(
            summary = "Describes how to report a vulnerability in Parison",
            description = "Returns the address vulnerabilities in Parison itself are reported to, the version of "
                    + "the running server to name in a report, how to report in the requested language, and the "
                    + "path of the machine-readable contact file. Questions about one server go to the people who "
                    + "run it. Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "The security information.")
    @GetMapping("/security")
    public SecurityInformation security(
            @Parameter(description = "The language of the text: `en`, `de` or `ja`, or a tag such as `ja-JP`. "
                    + "Any other language, or none, gets English.", example = "ja")
            @RequestParam(name = "language", required = false) @Nullable final String language) {
        return this.notices.security(language);
    }
}
