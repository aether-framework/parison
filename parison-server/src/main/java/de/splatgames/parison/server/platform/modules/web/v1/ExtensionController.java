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

package de.splatgames.parison.server.platform.modules.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.dto.ExtensionViews;
import de.splatgames.parison.server.platform.modules.service.ProjectExtensions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets the browser read what modules contribute to described extension points, at
 * {@code /api/v1/projects/{projectId}/extensions}.
 *
 * <p>Every refusal is an RFC 9457 problem document; see {@link ProjectExtensions} for the rules. The controller is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Extensions", description = "What modules contribute to the extension points other modules open, as far "
        + "as the owning module describes it for the browser.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/extensions", produces = MediaType.APPLICATION_JSON_VALUE)
public class ExtensionController {

    /**
     * Describes the contributions.
     */
    @NotNull
    private final ProjectExtensions extensions;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param extensions  describes the contributions
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExtensionController(@NotNull final ProjectExtensions extensions, @NotNull final CurrentUser currentUser) {
        this.extensions = Objects.requireNonNull(extensions, "extensions");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Describes the contributions to a point.
     *
     * @param projectId the project id
     * @param owner     the owning module's id
     * @param point     the point's name and major
     * @return the described contributions
     */
    @NotNull
    @Operation(summary = "Lists the contributions to a described extension point", description = "Returns, for a point "
            + "its owning module declares described, the description of every contribution of the modules enabled in "
            + "the project, such as the object kinds other modules add to maps. The owning module decides what a "
            + "description holds and documents it with the point. A point whose owning module is not enabled in the "
            + "project has no contributions there. A contribution whose description fails is left out and logged "
            + "against its module. Every member of the project may read it.")
    @ApiResponse(responseCode = "200", description = "The described contributions.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the person is no member, or no "
            + "installed, active module declares a described point of this id.")
    @GetMapping("/{owner}/{point}")
    public ExtensionViews.Described describe(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId")
                                             final UUID projectId,
                                             @Parameter(description = "The id of the module that owns the point.",
                                                     example = "core.map")
                                             @NotNull @PathVariable("owner") final String owner,
                                             @Parameter(description = "The point's name, an at sign and its major "
                                                     + "version.", example = "object-kinds@1")
                                             @NotNull @PathVariable("point")
                                             final String point) {
        return this.extensions.describe(projectId, owner, point, this.currentUser.require());
    }
}
