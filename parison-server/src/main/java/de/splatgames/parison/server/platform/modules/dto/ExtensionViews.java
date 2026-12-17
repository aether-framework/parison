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

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The bodies of {@code GET /api/v1/projects/{projectId}/extensions/{owner}/{point}}: what modules contribute to a
 * described extension point, as the browser reads it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.web.v1.ExtensionController
 */
public final class ExtensionViews {

    /**
     * Prevents instantiation; the class only holds the views.
     */
    private ExtensionViews() {
    }

    /**
     * The contributions to one described point.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param point the point's id
     * @param items the contributions, by contributor id, each contributor's in the order it contributed them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "What the modules enabled in the project contribute to a described extension point.")
    public record Described(
            @Schema(description = "The point's id: the owning module's id, a slash, the point's name, an at sign and "
                    + "its major version.", example = "core.map/object-kinds@1")
            @NotNull String point,
            @Schema(description = "The contributions, ordered by the contributing module's id; a module's own "
                    + "contributions keep the order it made them in. A contribution whose description failed is left "
                    + "out.")
            @NotNull @Unmodifiable List<Item> items) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component or an item is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Described {
            Objects.requireNonNull(point, "point");
            items = List.copyOf(items);
        }
    }

    /**
     * One contribution, described.
     *
     * <p>Instances are immutable and thread-safe as long as nobody changes the data node.
     *
     * @param contributor the contributing module's id
     * @param data        the description the owning module wrote of the contribution
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "One contribution to a described extension point.")
    public record Item(
            @Schema(description = "The id of the module that contributes.", example = "acme.npc")
            @NotNull String contributor,
            @Schema(description = "The description the owning module writes of the contribution; its shape is the "
                    + "owning module's, documented with the point.", example = "{\"id\": \"acme.npc:npc-spot\"}")
            @NotNull JsonNode data) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(contributor, "contributor");
            Objects.requireNonNull(data, "data");
        }
    }
}
