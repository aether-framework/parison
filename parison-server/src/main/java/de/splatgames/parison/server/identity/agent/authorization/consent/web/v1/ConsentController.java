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

package de.splatgames.parison.server.identity.agent.authorization.consent.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.agent.authorization.consent.dto.ConsentViews;
import de.splatgames.parison.server.identity.agent.authorization.consent.service.PendingConsents;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The consent API behind the shell's consent page: what a waiting agent sign-in asks for, and the person's answer.
 *
 * <p>The authorization endpoint sends the browser to {@code /connect?client_id=...&scope=...&state=...}. The page reads
 * the request with {@code GET /api/v1/agents/consent?state=...}, shows it, and on agreement sends the answer with
 * {@code POST /api/v1/agents/consent}. The page posts the answer's form to its action with the header
 * {@code X-Parison-Hand-Back: json}, which finishes the sign-in and answers with the address back to the client, code,
 * state and issuer included; the page then navigates there. Refusing posts the request's {@code deny} form the same
 * way. Without the header the authorization endpoint answers with the redirect itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Agents", description = "Connecting AI agents to the own account.")
@RestController
@RequestMapping(path = "/api/v1/agents/consent", produces = MediaType.APPLICATION_JSON_VALUE)
public class ConsentController {

    /**
     * Keeps waiting sign-ins.
     */
    @NotNull
    private final PendingConsents consents;

    /**
     * Checks the fresh proof.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Finds the signed-in person.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param consents    keeps waiting sign-ins
     * @param factors     checks the fresh proof
     * @param currentUser finds the signed-in person
     */
    public ConsentController(@NotNull final PendingConsents consents,
                             @NotNull final SecondFactors factors,
                             @NotNull final CurrentUser currentUser) {
        this.consents = Objects.requireNonNull(consents, "consents");
        this.factors = Objects.requireNonNull(factors, "factors");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Describes a waiting sign-in.
     *
     * @param state the server's state from the consent page's address
     * @return the request
     */
    @NotNull
    @Operation(summary = "Describes an agent's waiting sign-in", description = "The client, the address the "
            + "sign-in returns to and its host, whether that address is on the client's own machine, the scopes "
            + "asked for, and the form that refuses the sign-in. Only the person the sign-in waits for sees it.")
    @ApiResponse(responseCode = "200", description = "The waiting sign-in.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Agents are switched off on this server.")
    @ApiResponse(responseCode = "404", description = "No sign-in of the logged-in person waits with this state, or "
            + "it ended.")
    @GetMapping
    public ConsentViews.Request describe(
            @Parameter(description = "The server's state from the consent page's address.")
            @NotNull @RequestParam("state") final String state) {
        return this.consents.describe(this.currentUser.require(), state);
    }

    /**
     * Consents to a waiting sign-in.
     *
     * @param answer the person's answer
     * @return the form that finishes the sign-in
     */
    @NotNull
    @Operation(summary = "Connects an agent", description = "Creates the connection with the name, appearance, mode "
            + "and grant the person chose, and returns the form that finishes the sign-in: post it to its action "
            + "as application/x-www-form-urlencoded with the header X-Parison-Hand-Back: json, and the answer is "
            + "{\"location\": \"...\"}, the address back to the client with the code, state and issuer, for the page "
            + "to navigate to (without the header, the authorization endpoint redirects there). Needs a sign-in or "
            + "confirmation in the last minutes from a browser; an API token never connects an agent.")
    @ApiResponse(responseCode = "200", description = "The connection exists; the form finishes the sign-in.")
    @ApiResponse(responseCode = "400", description = "The body is not JSON of this shape, or the mode is unknown.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "An API token was used, the last sign-in is not recent (problem "
            + "type urn:parison:problem:confirm-identity), or agents are switched off.")
    @ApiResponse(responseCode = "404", description = "No sign-in of the logged-in person waits with this state, or "
            + "it ended.")
    @ApiResponse(responseCode = "409", description = "The sign-in was answered already.")
    @ApiResponse(responseCode = "422", description = "The name, mode or grant is not valid.")
    @ApiResponse(responseCode = "503", description = "The server keeps no agent connections yet.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ConsentViews.Form consent(@NotNull @RequestBody final ConsentViews.Answer answer) {
        this.factors.requireSensitive();
        return this.consents.consent(this.currentUser.require(), answer);
    }
}
