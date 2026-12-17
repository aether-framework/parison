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

package de.splatgames.parison.server.platform.modules.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The name a module gave itself when the server last loaded it, as returned by {@code GET /api/v1/modules/names}.
 *
 * <p>The server keeps the name after the module's jar is gone, so the documents a project keeps of it are still named
 * the way the module named them, never by its id. Instances are immutable and thread-safe.
 *
 * @param id           the module id
 * @param displayName  the name users see, in the module's own language
 * @param displayNames the name in other languages by BCP 47 language tag, sorted by tag; empty if the module declared
 *                     no translation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.web.v1.ModuleController
 */
@Schema(description = "The name a module gave itself when the server last loaded it, kept after its jar is gone.")
public record ModuleName(
        @Schema(description = "The module id.", example = "acme.npc")
        @NotNull String id,
        @Schema(description = "The name users see, in the module's own language.", example = "Characters")
        @NotNull String displayName,
        @Schema(description = "The name in other languages, by BCP 47 language tag. Show the entry for the user's "
                + "interface language, trying the tag with its last subtags removed (de-AT, then de), and "
                + "displayName if none fits. Left out if the module declared no translation.",
                example = "{\"de\": \"Figuren\", \"ja\": \"キャラクター\"}")
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @NotNull @Unmodifiable Map<String, String> displayNames) {

    /**
     * Validates the components and copies the translations, sorted by tag.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleName {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        displayNames = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(displayNames,
                "displayNames")));
    }
}
