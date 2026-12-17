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

package de.splatgames.parison.server.identity.agent.authorization.consent.dto;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The bodies of the consent API, which the consent page of the shell uses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConsentViews {

    /**
     * Prevents instantiation; the class only holds the records.
     */
    private ConsentViews() {
    }

    /**
     * A client's request to connect, as the consent page shows it.
     *
     * @param state  the server's state of the request, which the page passes back
     * @param client the client and where the code goes
     * @param scopes the scopes the client asks for
     * @param deny   the form that refuses the request, to post from the page as a whole-page navigation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A client's request to connect an agent, waiting for the signed-in person's answer.")
    public record Request(@Schema(description = "The server's state of the request; pass it back when answering.")
                          @NotNull String state,
                          @Schema(description = "The client and where the sign-in returns to.")
                          @NotNull Client client,
                          @Schema(description = "The scopes the client asks for.")
                          @NotNull @Unmodifiable List<String> scopes,
                          @Schema(description = "The form that refuses the request; post it to its action as a "
                                  + "whole-page navigation, and the browser returns to the client with "
                                  + "access_denied.")
                          @NotNull Form deny) {
    }

    /**
     * The client of a request, as it describes itself, and where the code would go.
     *
     * @param id           the client's OAuth client id
     * @param name         the name the client registered; a claim, not a verified fact
     * @param redirectUri  the address the sign-in returns to
     * @param redirectHost the host of that address, which the page shows prominently
     * @param loopback     whether the address is on the client's own machine ({@code localhost}, {@code 127.0.0.1}
     *                     or {@code [::1]}); the page then says so and offers the address back to copy
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The client of a request and where the code goes.")
    public record Client(@Schema(description = "The client's OAuth client id.") @NotNull String id,
                         @Schema(description = "The name the client registered, a claim of the client.")
                         @NotNull String name,
                         @Schema(description = "The address the sign-in returns to.") @NotNull String redirectUri,
                         @Schema(description = "The host of that address.") @NotNull String redirectHost,
                         @Schema(description = "Whether the address is on the client's own machine.")
                         boolean loopback) {
    }

    /**
     * The person's answer: what the agent is called, how it appears, its mode and what it may reach.
     *
     * @param state          the server's state of the request
     * @param name           the name the agent appears with, 1 to 128 characters after trimming
     * @param ownParticipant whether the agent appears as a participant of its own, or with the person's avatar
     * @param mode           the loosest way the agent may store its changes
     * @param grant          what the agent may reach, in the stored form of a connection grant
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The person's consent: the agent's name, appearance, mode and grant.")
    public record Answer(@Schema(description = "The server's state of the request.") @Nullable String state,
                         @Schema(description = "The agent's name, 1 to 128 characters.") @Nullable String name,
                         @Schema(description = "Whether the agent appears as a participant of its own.")
                         boolean ownParticipant,
                         @Schema(description = "The loosest way the agent may store its changes.")
                         @Nullable AgentMode mode,
                         @Schema(description = "What the agent may reach: {\"projects\": [...]} as a connection "
                                 + "grant.")
                         @Nullable JsonNode grant) {
    }

    /**
     * A form for the page to post to the authorization endpoint with the header {@code X-Parison-Hand-Back: json}, so
     * the endpoint answers with the address back to the client and the page navigates there itself.
     *
     * @param action the path to post to
     * @param fields the fields in order; a name may repeat
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A form to post as application/x-www-form-urlencoded with the header "
            + "X-Parison-Hand-Back: json; the answer is {\"location\": \"...\"}, the address back to the client.")
    public record Form(@Schema(description = "The path to post to.") @NotNull String action,
                       @Schema(description = "The fields in order; a name may repeat.")
                       @NotNull @Unmodifiable List<Field> fields) {
    }

    /**
     * One field of a form.
     *
     * @param name  the field's name
     * @param value its value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "One field of a form.")
    public record Field(@Schema(description = "The name.") @NotNull String name,
                        @Schema(description = "The value.") @NotNull String value) {
    }
}
