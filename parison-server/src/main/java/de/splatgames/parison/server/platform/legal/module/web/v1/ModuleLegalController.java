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

package de.splatgames.parison.server.platform.legal.module.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.legal.module.dto.ModuleLegalInfo;
import de.splatgames.parison.server.platform.legal.module.dto.ModuleLegalText;
import de.splatgames.parison.server.platform.legal.module.service.ModuleLegalNotices;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves what the installed modules declare about their licenses and notices, at {@code /api/v1/legal/modules}.
 *
 * <p>The endpoint is readable without signing in, like the other legal notices.
 *
 * <p>The controller is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleLegalNotices
 */
@Tag(name = "Module licenses", description = "What each installed module declares about its license, copyright and "
        + "third-party notices. Readable without signing in.")
@RestController
@RequestMapping(path = "/api/v1/legal/modules", produces = MediaType.APPLICATION_JSON_VALUE)
public class ModuleLegalController {

    /**
     * The module notices.
     */
    @NotNull
    private final ModuleLegalNotices notices;

    /**
     * Creates the controller.
     *
     * @param notices the module notices
     * @throws NullPointerException if {@code notices} is {@code null}
     */
    public ModuleLegalController(@NotNull final ModuleLegalNotices notices) {
        this.notices = Objects.requireNonNull(notices, "notices");
    }

    /**
     * Lists the legal declaration of every active module.
     *
     * @return one entry per active module
     */
    @NotNull
    @Operation(
            summary = "Lists what the installed modules declare about their licenses",
            description = "Returns, for every active module, its id, name and version and what it declares through "
                    + "the module API: license (an SPDX identifier or expression), copyright line, bundled "
                    + "third-party components, the keys of the license texts it ships, trademark lines and "
                    + "notices with their translations. A module that declares nothing is listed "
                    + "with declared false and no license; Parison never assumes one. "
                    + "Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "One entry per active module.")
    @GetMapping
    public List<ModuleLegalInfo> modules() {
        return this.notices.modules();
    }

    /**
     * Returns one license text a module ships.
     *
     * @param module the module id
     * @param key    the key of the text
     * @return the text and what it is the license of
     * @throws ApiException 404 if no active module has the id or it ships no such text
     */
    @NotNull
    @Operation(
            summary = "Returns one license text a module ships",
            description = "Returns the full text of the module's own license or of the license of a library it "
                    + "brings along, as the file in the module's jar has it, with the name, version and license it "
                    + "belongs to. Only texts the module declares can be read, by the key the list of modules names. "
                    + "Needs no authentication.")
    @ApiResponse(responseCode = "200", description = "The license text.")
    @ApiResponse(responseCode = "404", description = "No active module has this id, or it ships no text with this "
            + "key.")
    @GetMapping("/{module}/texts/{key}")
    public ModuleLegalText text(
            @Parameter(description = "The module id.", example = "parison.map")
            @PathVariable("module") @NotNull final String module,
            @Parameter(description = "The key of the text, as the list of modules names it.", example = "library-1")
            @PathVariable("key") @NotNull final String key) {
        return this.notices.text(module, key).orElseThrow(() -> ApiException.notFound("The module " + module
                + " ships no license text with the key " + key + "."));
    }
}
