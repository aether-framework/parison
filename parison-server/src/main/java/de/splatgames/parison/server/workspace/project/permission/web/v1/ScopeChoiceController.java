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


package de.splatgames.parison.server.workspace.project.permission.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.project.permission.dto.ScopeChoiceViews;
import de.splatgames.parison.server.workspace.project.permission.service.ScopeChoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the scopes of a project's modules and the values each offers, for the pickers that narrow a member or a
 * team to some values, such as some languages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project permissions", description = "What members and teams may do per module and scope, and what "
        + "agents may do in a project.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/rules/scopes", produces = MediaType.APPLICATION_JSON_VALUE)
public class ScopeChoiceController {

    /**
     * Lists the scopes.
     */
    @NotNull
    private final ScopeChoiceService choices;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param choices     lists the scopes
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ScopeChoiceController(@NotNull final ScopeChoiceService choices, @NotNull final CurrentUser currentUser) {
        this.choices = Objects.requireNonNull(choices, "choices");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the scopes of a project's modules with the values the project offers.
     *
     * @param projectId the project id
     * @return the scopes
     */
    @NotNull
    @Operation(summary = "Lists the scopes a project's modules declare, with their values", description = "Needs "
            + "ADMIN, like the rules. Only modules turned on in the project are listed, in the project's order, each "
            + "module's scopes in the order it declares them. The values are what the module offers in this project "
            + "(such as its languages), each id once; a module whose listing fails offers none.")
    @ApiResponse(responseCode = "200", description = "The scopes; empty when no turned-on module declares one.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN, or the request comes from an "
            + "agent.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user cannot reach it.")
    @GetMapping
    public List<ScopeChoiceViews.ScopeChoiceView> list(@Parameter(description = "The project id.") @NotNull
                                                       @PathVariable("projectId") final UUID projectId) {
        return this.choices.list(projectId, this.currentUser.require()).stream().map(choice -> new ScopeChoiceViews
                .ScopeChoiceView(choice.moduleId(), choice.scopeId(), choice.title(), choice.values().stream()
                .map(value -> new ScopeChoiceViews.ScopeValueView(value.id(), value.displayName())).toList()))
                .toList();
    }
}
