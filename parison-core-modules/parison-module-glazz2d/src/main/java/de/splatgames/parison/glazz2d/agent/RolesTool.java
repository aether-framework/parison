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

import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.contract.ContractChecks;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The tool {@link Glazz2dAgent#LAYER_ROLES_READ}: what each layer of a map means to the Glazz2D engine.
 *
 * <p>It reads only the map's head, so it answers for a map of any size, and it changes nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RolesTool {

    /**
     * Prevents instantiation; the tool is a function.
     */
    private RolesTool() {
    }

    /**
     * Reads the roles of a map's layers.
     *
     * @param call the call
     * @return the roles
     * @throws ToolFailure if the caller may read no map of the id
     */
    @NotNull
    static ToolResult<RoleReading.RolesRead> read(@NotNull final ToolCall<RoleReading.ReadRoles> call)
            throws ToolFailure {
        final MapSource.OpenMap map = MapSource.of(call).head(call.input().map());
        return ToolResult.of(roles(map));
    }

    /**
     * Describes the roles of a map's layers.
     *
     * @param map the map's head
     * @return the roles
     */
    @NotNull
    static RoleReading.RolesRead roles(@NotNull final MapSource.OpenMap map) {
        final MapHead head = map.head();
        final List<RoleReading.LayerRead> layers = new ArrayList<>();
        for (final Layer layer : head.allLayers()) {
            final Optional<String> role = Glazz2dRoles.roleOf(head, layer);
            final Optional<String> recognized = role.map(name -> layer.className().equals(Glazz2dRoles.id(name))
                    ? "class" : "name");
            layers.add(new RoleReading.LayerRead(layer.id(), layer.name(), kind(layer.kind()), role, recognized,
                    Glazz2dRoles.roleOf(head, layer, true), Glazz2dRoles.seasonOf(layer)));
        }
        final boolean engine = Glazz2dRoles.engineMap(head);
        return new RoleReading.RolesRead(map.id(), map.name(), engine, why(head, engine), List.copyOf(layers),
                catalog());
    }

    /**
     * Explains why a map is or is not one of the engine's.
     *
     * @param head   the map's head
     * @param engine whether it is
     * @return the explanation, in English
     */
    @NotNull
    private static String why(@NotNull final MapHead head, final boolean engine) {
        if (!"orthogonal".equals(head.orientation())) {
            return "The map is " + head.orientation() + "; the engine reads only orthogonal maps, so layers have "
                    + "roles here only through their class.";
        }
        if (engine) {
            return "The map is orthogonal and carries the map property " + ContractChecks.MARKER + " or the class "
                    + Glazz2dRoles.id("map") + ", so layers have roles by their names as well as by their class.";
        }
        return "The map has neither the map property " + ContractChecks.MARKER + " nor the class "
                + Glazz2dRoles.id("map") + ", so layers have roles here only through their class; the world export "
                + "still finds them by their names.";
    }

    /**
     * Lists every role the engine knows.
     *
     * @return the roles, in the order the module contributes them
     */
    @NotNull
    @Unmodifiable
    private static List<RoleReading.RoleRead> catalog() {
        final List<RoleReading.RoleRead> roles = new ArrayList<>();
        for (final String name : Glazz2dRoles.names()) {
            final LayerRole role = Glazz2dRoles.role(name).orElseThrow();
            roles.add(new RoleReading.RoleRead(name, Glazz2dRoles.id(name), role.displayName().text(),
                    role.layerKinds().stream().map(RolesTool::kind).toList(), role.names(), role.maxPerMap()));
        }
        return List.copyOf(roles);
    }

    /**
     * Names a layer kind as the tools write it.
     *
     * @param kind the kind
     * @return its name in lower case, such as {@code objects}
     */
    @NotNull
    static String kind(@NotNull final LayerKind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }
}
