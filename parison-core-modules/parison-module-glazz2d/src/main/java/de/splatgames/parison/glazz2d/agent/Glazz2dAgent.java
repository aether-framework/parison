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

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What the Glazz2D module offers agents: tools that read and check maps for the engine, and the engine's world of a
 * map as resources.
 *
 * <p>Every tool only reads. A map belongs to the Map module, so Glazz2D never changes one: an agent that fixes what
 * these tools find does so with the Map module's tools.
 * <ul>
 *   <li>{@link #LAYER_ROLES_READ}: what each layer of a map means to the engine, from the map's head alone.</li>
 *   <li>{@link #CONTRACT_PROBLEMS_READ}: whether the engine's contract applies to a map, and what breaks it.</li>
 *   <li>{@link #WORLD_EXPORT_READ}: what the format "Glazz2D world" writes for a map, or why it refuses it.</li>
 *   <li>{@link #WORLD_FILES} and {@link #WORLD_FILE}: the files of a map's world, to read.</li>
 * </ul>
 *
 * <p>The Map module is an optional dependency, so declaring all this never touches its classes; a call made while
 * the Map module is missing fails with a sentence that says so.
 *
 * <p>All members are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Glazz2dAgent {

    /**
     * The tool that reads the roles of a map's layers.
     */
    @NotNull
    public static final ToolRef<RoleReading.ReadRoles, RoleReading.RolesRead> LAYER_ROLES_READ =
            ToolRef.of(Glazz2dModule.ID, "layer_roles_read", 1, RoleReading.ReadRoles.class,
                    RoleReading.RolesRead.class);

    /**
     * The tool that reads the problems the engine's contract finds on a map.
     */
    @NotNull
    public static final ToolRef<ContractReading.ReadContract, ContractReading.ContractRead> CONTRACT_PROBLEMS_READ =
            ToolRef.of(Glazz2dModule.ID, "contract_problems_read", 1, ContractReading.ReadContract.class,
                    ContractReading.ContractRead.class);

    /**
     * The tool that reads what the Glazz2D world export writes for a map, or why it refuses it.
     */
    @NotNull
    public static final ToolRef<WorldReading.ReadWorld, WorldReading.WorldRead> WORLD_EXPORT_READ =
            ToolRef.of(Glazz2dModule.ID, "world_export_read", 1, WorldReading.ReadWorld.class,
                    WorldReading.WorldRead.class);

    /**
     * The list of the files of a map's Glazz2D world, as JSON: each file's path, size, media type and address.
     */
    @NotNull
    public static final ResourceRef WORLD_FILES = ResourceRef.of(Glazz2dModule.ID, "world_files", "maps/{map}/world",
            "application/json");

    /**
     * One file of a map's Glazz2D world: the world file and the chunks as text, the collision bitfields as PNG.
     */
    @NotNull
    public static final ResourceRef WORLD_FILE = ResourceRef.of(Glazz2dModule.ID, "world_file",
            "maps/{map}/world/{file}", "application/octet-stream");

    /**
     * The class whose absence tells that the Map module is not loaded.
     */
    @NotNull
    private static final String MAP_API = "de.splatgames.parison.map.api.MapApi";

    /**
     * Prevents instantiation; the class only holds the declarations.
     */
    private Glazz2dAgent() {
    }

    /**
     * Declares the tools and resources.
     *
     * <p>The providers reach the Map module's classes only when they run, never while the module is defined.
     *
     * @param module the module's declaration
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.tool(LAYER_ROLES_READ, call -> {
            requireMaps();
            return RolesTool.read(call);
        })
                .title("Read Glazz2D layer roles")
                .description("Tells what each layer of a map means to the Glazz2D engine (collision, seasons, "
                        + "ambient life, lights and more) and why, from the map's layer list alone; it changes "
                        + "nothing.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(CONTRACT_PROBLEMS_READ, call -> {
            requireMaps();
            return ContractTool.read(call);
        })
                .title("Check a map for Glazz2D")
                .description("Tells whether the Glazz2D engine's map contract applies to a map and lists what breaks "
                        + "it, as the map editor shows it; it changes nothing.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.tool(WORLD_EXPORT_READ, call -> {
            requireMaps();
            return WorldTool.read(call);
        })
                .title("Preview the Glazz2D world")
                .description("Tells which files the Glazz2D world export writes for a map (chunks, world file and "
                        + "collision bitfields per season), or why it refuses the map; it changes nothing.")
                .intent(ToolIntent.READ)
                .idempotent(true);
        module.resource(WORLD_FILES, new Files())
                .title("Glazz2D world files")
                .description("The files the Glazz2D world export writes for a map, each with its size and address");
        module.resource(WORLD_FILE, new OneFile())
                .title("Glazz2D world file")
                .description("One file of a map's Glazz2D world: the world file, a chunk or a collision bitfield");
    }

    /**
     * Fails a call made while the Map module is not loaded, before any of its classes is touched.
     *
     * @throws ToolFailure if the Map module is not loaded
     */
    static void requireMaps() throws ToolFailure {
        try {
            Class.forName(MAP_API, false, Glazz2dAgent.class.getClassLoader());
        } catch (final ClassNotFoundException | LinkageError missing) {
            throw new ToolFailure("The Map module is not installed or not loaded, so there are no maps to read");
        }
    }

    /**
     * The provider of {@link #WORLD_FILES}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Files implements ResourceProvider {

        /**
         * Creates the provider.
         */
        Files() {
            // Stateless.
        }

        /**
         * Lists the world of every map the caller may read and the format writes.
         *
         * @param call what the caller may read
         * @return one entry per map; none while the Map module is not loaded
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            try {
                requireMaps();
            } catch (final ToolFailure missing) {
                return List.of();
            }
            return WorldFiles.list(call);
        }

        /**
         * Reads the list of a map's world files.
         *
         * @param call      what the caller may read
         * @param variables the map's id
         * @return the list, as JSON
         * @throws ToolFailure if the caller may read no such map or its world cannot be written
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            requireMaps();
            return WorldFiles.files(call, variables);
        }
    }

    /**
     * The provider of {@link #WORLD_FILE}; it lists nothing, the list of {@link #WORLD_FILES} names every file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OneFile implements ResourceProvider {

        /**
         * Creates the provider.
         */
        OneFile() {
            // Stateless.
        }

        /**
         * Reads one file of a map's world.
         *
         * @param call      what the caller may read
         * @param variables the map's id and the file's path
         * @return the file
         * @throws ToolFailure if the caller may read no such map, its world cannot be written or has no such file
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            requireMaps();
            return WorldFiles.file(call, variables);
        }
    }
}
