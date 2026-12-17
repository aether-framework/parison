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

package de.splatgames.parison.server.platform.modules.action.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.action.ActionRunner;
import de.splatgames.parison.server.platform.modules.action.dto.ActionViews;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lets a module's browser code run an action of its module, at
 * {@code /api/v1/projects/{projectId}/modules/{module}/actions/{name}}.
 *
 * <p>The body is read up to {@code parison.actions.max-body-bytes}, one mebibyte unless that says otherwise; an action
 * carries what a person asked for on one page, not a file. Every refusal is an RFC 9457 problem document; see
 * {@link ActionRunner} for the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Module actions", description = "Typed server code a module offers its own browser code. An action runs "
        + "for the person who is signed in, never with more rights than that person, and stores everything it changes "
        + "together or nothing at all.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/modules/{module}/actions",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class ActionController {

    /**
     * The JSON mapper the body is read with.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Runs the actions.
     */
    @NotNull
    private final ActionRunner runner;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * The largest body read, in bytes.
     */
    private final int maxBodyBytes;

    /**
     * Creates the controller.
     *
     * @param runner       runs the actions
     * @param currentUser  returns the account of the current request
     * @param maxBodyBytes the largest body read, in bytes, positive
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code maxBodyBytes} is not positive
     */
    public ActionController(@NotNull final ActionRunner runner,
                            @NotNull final CurrentUser currentUser,
                            @Value("${parison.actions.max-body-bytes:1048576}") final int maxBodyBytes) {
        this.runner = Objects.requireNonNull(runner, "runner");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        if (maxBodyBytes < 1) {
            throw new IllegalArgumentException("The body limit of actions must be positive");
        }
        this.maxBodyBytes = maxBodyBytes;
    }

    /**
     * Runs an action.
     *
     * @param projectId the project id
     * @param module    the module's id
     * @param name      the action's name
     * @param request   the request, whose body is read up to the limit
     * @return the output and how many changes were stored
     * @throws IOException if the body cannot be read
     */
    @NotNull
    @Operation(summary = "Runs a module action", description = "Runs an action of a module enabled in the project for "
            + "the person who is signed in, and stores what it changed. The action may run actions of the modules its "
            + "module depends on; their changes join it. Every change is checked against the person's rights and "
            + "against the module that made it, which may change only its own documents; all changes are stored "
            + "together in one step of the history under the person, or none is. An action that changes nothing "
            + "writes nothing.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "The version the browser code was built against and the input.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ActionViews.Run.class))))
    @ApiResponse(responseCode = "200", description = "The action ran and everything it changed was stored.",
            content = @Content(schema = @Schema(implementation = ActionViews.Answer.class)))
    @ApiResponse(responseCode = "400", description = "The body is no JSON object, or the input does not fit the "
            + "action's input record. Nothing was changed.")
    @ApiResponse(responseCode = "403", description = "The person may no longer change a document the action changes. "
            + "Nothing was changed.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the person is no member, the module "
            + "is not enabled or not visible to the person, it has no action of this name, or the action runs only "
            + "inside the actions and agent tools of modules.")
    @ApiResponse(responseCode = "409", description = "The action is at another version than the page was built for, "
            + "or its changes could not be stored, such as a change the person may not make or a change of a "
            + "document of another module. The problem's detail says which. Nothing was changed.")
    @ApiResponse(responseCode = "413", description = "The body is larger than the limit for actions.")
    @ApiResponse(responseCode = "422", description = "The action refused, with a sentence for the person. Nothing was "
            + "changed.")
    @ApiResponse(responseCode = "429", description = "Too many actions are still running for the person in this "
            + "project, in the project or on the server; code that outlived its time counts until it really ends. "
            + "The problem's detail says which limit was reached. The action did not run; nothing was changed.")
    @ApiResponse(responseCode = "502", description = "The module's code failed, returned something it does not "
            + "declare, or did not finish in time. This is a fault of the module; nothing was changed.")
    @PostMapping(path = "/{name}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ActionViews.Answer run(@Parameter(description = "The project id.") @NotNull
                                  @PathVariable("projectId") final UUID projectId,
                                  @Parameter(description = "The id of the module whose action runs.",
                                          example = "core.characters")
                                  @NotNull @PathVariable("module") final String module,
                                  @Parameter(description = "The action's name.", example = "rename_everywhere")
                                  @NotNull @PathVariable("name") final String name,
                                  @NotNull final HttpServletRequest request) throws IOException {
        final ActionViews.Run body = this.read(request);
        return this.runner.run(projectId, module, name, body.version(), body.input(), this.currentUser.require());
    }

    /**
     * Reads the body up to the limit.
     *
     * @param request the request
     * @return the body
     * @throws IOException  if the body cannot be read
     * @throws ApiException 413 if the body is larger than the limit, 400 if it is no fitting JSON object
     */
    @NotNull
    private ActionViews.Run read(@NotNull final HttpServletRequest request) throws IOException {
        final byte[] bytes;
        try (InputStream in = request.getInputStream()) {
            bytes = in.readNBytes(this.maxBodyBytes + 1);
        }
        if (bytes.length > this.maxBodyBytes) {
            throw ApiException.tooLarge("The body of an action may be at most " + this.maxBodyBytes + " bytes.");
        }
        final ActionViews.Run body;
        try {
            body = JSON.readValue(bytes, ActionViews.Run.class);
        } catch (final JacksonException unreadable) {
            throw ApiException.badRequest("The body is no JSON object with a version and an input.");
        }
        if (body == null || body.version() < 1) {
            throw ApiException.badRequest("The body names no version of the action.");
        }
        return body;
    }
}
