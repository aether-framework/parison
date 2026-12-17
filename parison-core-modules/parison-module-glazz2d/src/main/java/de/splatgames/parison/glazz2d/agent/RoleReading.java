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
package de.splatgames.parison.glazz2d.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The input and output of {@link Glazz2dAgent#LAYER_ROLES_READ}: what each layer of a map means to the Glazz2D
 * engine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RoleReading {

    /**
     * Prevents instantiation; the class only holds records.
     */
    private RoleReading() {
    }

    /**
     * The input of {@link Glazz2dAgent#LAYER_ROLES_READ}.
     *
     * @param map the map's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadRoles(@ToolField(value = "Id of the map", maxLength = 200) String map) {
    }

    /**
     * The output of {@link Glazz2dAgent#LAYER_ROLES_READ}.
     *
     * @param map       the map's id
     * @param name      the map's name
     * @param engineMap whether the map is one of the engine's, on which layers have roles by their names
     * @param why       why the map is or is not one of the engine's, in English
     * @param layers    every layer of the map in its order, groups and the layers in them included
     * @param roles     every role the engine knows, to give a layer a role through the Map module's tools
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RolesRead(@ToolField("Id of the map") String map,
                            @ToolField("Name of the map") String name,
                            @ToolField("Whether the map is one of the engine's, where layers have roles by their "
                                    + "names") boolean engineMap,
                            @ToolField("Why the map is or is not one of the engine's") String why,
                            @ToolField("Every layer of the map in its order, groups and their layers included")
                            List<LayerRead> layers,
                            @ToolField("Every role the engine knows") List<RoleRead> roles) {
    }

    /**
     * One layer and its role.
     *
     * @param id           the layer's id
     * @param name         the layer's name
     * @param kind         the layer's kind: {@code tiles}, {@code objects}, {@code data}, {@code image} or
     *                     {@code group}
     * @param role         the layer's role on this map; empty for none
     * @param recognizedBy how the role was found: {@code class} for a layer whose class is the role's id,
     *                     {@code name} for one recognized by its name; empty for no role
     * @param exportRole   the role the Glazz2D world export gives the layer, which recognizes names on every map;
     *                     empty for none
     * @param season       the season the layer's {@code season} property names; empty for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record LayerRead(@ToolField("Id of the layer") String id,
                            @ToolField("Name of the layer") String name,
                            @ToolField("Kind of the layer: tiles, objects, data, image or group") String kind,
                            @ToolField("The layer's role on this map; absent for none") Optional<String> role,
                            @ToolField("How the role was found: class or name; absent for no role")
                            Optional<String> recognizedBy,
                            @ToolField("The role the Glazz2D world export gives the layer; absent for none")
                            Optional<String> exportRole,
                            @ToolField("The season its season property names; absent for none")
                            Optional<String> season) {
    }

    /**
     * One role the engine knows.
     *
     * @param name       the role's name, such as {@code collision}
     * @param id         the class that gives a layer the role on any map, such as {@code core.glazz2d:collision}
     * @param title      the role's name people read, in English
     * @param layerKinds the kinds of layer the role applies to
     * @param names      the layer names that have the role on the engine's maps
     * @param maxPerMap  the most layers of a map with the role; 0 for no limit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RoleRead(@ToolField("Name of the role") String name,
                           @ToolField("Class that gives a layer the role on any map") String id,
                           @ToolField("Name of the role people read") String title,
                           @ToolField("Kinds of layer the role applies to") List<String> layerKinds,
                           @ToolField("Layer names that have the role on the engine's maps") List<String> names,
                           @ToolField("Most layers of a map with the role; 0 for no limit") int maxPerMap) {
    }
}
