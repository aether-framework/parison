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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.EntityTags;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.dev.ModuleDevUi;
import de.splatgames.parison.server.platform.modules.dto.IllustrationView;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.platform.modules.dto.ModuleName;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.service.ModuleMapper;
import de.splatgames.parison.server.platform.modules.service.ModuleNames;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lists the installed modules at {@code GET /api/v1/modules}, the names of every module the server has loaded at
 * {@code GET /api/v1/modules/names}, and serves the checked illustrations of active modules at
 * {@code GET /api/v1/modules/{id}/illustrations/{name}}.
 *
 * <p>The controller is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleInfo
 */
@Tag(name = "Modules", description = "The modules installed on the server.")
@RestController
@RequestMapping(path = "/api/v1/modules", produces = MediaType.APPLICATION_JSON_VALUE)
public class ModuleController {

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The UIs served from development folders.
     */
    @NotNull
    private final ModuleDevUi devUi;

    /**
     * Returns the account of the current request, which decides how much the warnings reveal.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * The names of every module the server has loaded.
     */
    @NotNull
    private final ModuleNames names;

    /**
     * Creates the controller.
     *
     * @param registry    the installed modules
     * @param devUi       the UIs served from development folders
     * @param currentUser returns the account of the current request
     * @param names       the names of every module the server has loaded
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModuleController(@NotNull final ModuleRegistry registry,
                            @NotNull final ModuleDevUi devUi,
                            @NotNull final CurrentUser currentUser,
                            @NotNull final ModuleNames names) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.devUi = Objects.requireNonNull(devUi, "devUi");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.names = Objects.requireNonNull(names, "names");
    }

    /**
     * Lists every installed module, active or failed.
     *
     * @return the modules in file-name order of their jars
     */
    @NotNull
    @Operation(
            summary = "Lists the installed modules",
            description = "Returns every jar of the modules directory in file-name order, with its state. A module "
                    + "that could not be loaded is listed as FAILED with the reasons, so an administrator can fix it; "
                    + "so is a module disabled with the setting parison.modules.disabled. An active module with a "
                    + "browser UI describes it in ui, from which the shell loads its editors; ui.development is true "
                    + "while the UI is served from a local folder in development mode. Only administrators see in "
                    + "the warnings where such a folder lies and why its latest rebuild failed. Every jar carries "
                    + "its hash and modification time, so administrators can tell which build is installed.")
    @ApiResponse(responseCode = "200", description = "The installed modules.")
    @GetMapping
    public List<ModuleInfo> modules() {
        final boolean administrator = this.currentUser.require().administrator();
        return this.registry.modules().stream().map(module -> ModuleMapper.info(module, this.devUi.uiOf(module),
                this.devUi.warningsOf(module, administrator), this.registry.contributions(),
                id -> this.registry.find(id).isPresent(), this.registry.contributedFormats(),
                this.registry.contributedViewFormats())).toList();
    }

    /**
     * Returns one checked illustration of an active module.
     *
     * <p>Every signed-in person may read it, whether or not a project of theirs has the module turned on, because the
     * places that choose modules show them before they are turned on. The answer changes only when the module jar
     * does, so it carries an entity tag and the client revalidates it.
     *
     * @param id          the module id
     * @param name        the illustration name
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @return the illustration, or {@code 304 Not Modified}
     * @throws ApiException with status 404 if the module is not active or declares no such illustration
     */
    @NotNull
    @Operation(
            summary = "Returns one illustration of a module",
            description = "Returns a picture an active module ships in its jar, which the server checked when it "
                    + "loaded the module: a tree of plain SVG shapes in color layers, without text, links, styles, "
                    + "scripts or animation, plus the steps of its scene when it has one. The module list names every "
                    + "illustration with this path in illustrations[].url; activities and the cover refer to them by "
                    + "name. Build the picture element by element and color each data-layer from the theme. The "
                    + "answer carries an entity tag; send it in If-None-Match to revalidate.")
    @ApiResponse(responseCode = "200", description = "The illustration.")
    @ApiResponse(responseCode = "304", description = "The client holds the illustration already; no body.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "The module is not installed or not active, or declares no "
            + "illustration of that name.")
    @GetMapping("/{id}/illustrations/{name}")
    public ResponseEntity<IllustrationView> illustration(
            @Parameter(description = "The module id.", example = "acme.tilemap") @NotNull @PathVariable("id")
            final String id,
            @Parameter(description = "The illustration name.", example = "place-objects")
            @NotNull @PathVariable("name") final String name,
            @Parameter(description = "Entity tags the client holds.", in = ParameterIn.HEADER)
            @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) final String ifNoneMatch) {
        this.currentUser.require();
        final InstalledModule module = ModuleId.isValid(id) ? this.registry.find(ModuleId.of(id)).orElse(null)
                : null;
        final Illustration illustration = module == null || module.state() != InstalledModule.State.ACTIVE ? null
                : module.illustrations().get(name);
        if (illustration == null) {
            throw ApiException.notFound("Module " + id + " has no illustration " + name + "; take the path from "
                    + "illustrations[].url of GET /api/v1/modules");
        }
        final IllustrationView view = ModuleMapper.illustration(id, illustration);
        final String tag = EntityTags.quote("i" + Integer.toHexString(view.hashCode()));
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).cacheControl(CacheControl.noCache())
                    .build();
        }
        return ResponseEntity.ok().eTag(tag).cacheControl(CacheControl.noCache()).body(view);
    }

    /**
     * Lists the name of every module the server has loaded, installed now or not.
     *
     * @return the names, sorted by module id
     */
    @NotNull
    @Operation(
            summary = "Lists the names of every module the server has loaded",
            description = "Returns, for every module the server has ever loaded, the name it gave itself the last "
                    + "time, with its translations, sorted by module id. A project keeps the documents of a module "
                    + "whose jar was removed; this list is what still names them, so a client never shows a module "
                    + "id where a name belongs. A module that is installed is listed here too.")
    @ApiResponse(responseCode = "200", description = "The names.")
    @GetMapping("/names")
    public List<ModuleName> names() {
        return this.names.names();
    }
}
