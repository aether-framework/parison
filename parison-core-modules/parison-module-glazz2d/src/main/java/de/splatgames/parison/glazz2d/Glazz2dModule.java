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
package de.splatgames.parison.glazz2d;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.glazz2d.agent.Glazz2dAgent;
import de.splatgames.parison.glazz2d.engine.EngineFile;
import de.splatgames.parison.glazz2d.engine.EngineFileFormat;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.payload.PayloadType;
import org.jetbrains.annotations.NotNull;

/**
 * The Glazz2D module: what the Glazz2D engine needs from a map, added to the Map module through its extension points.
 *
 * <p>The module's one document type keeps the engine's data files beside the maps, such as {@code seasons.json} and
 * {@code weather.json}, byte for byte. Everything else it adds lives in the Map module's documents: layer
 * roles that say what a layer means to the engine, the per-tile collision masks as tile data of tilesets, walkability
 * from the collision, the checks of a map's property contract, and the formats "Glazz2D world" for maps and "Glazz2D
 * collision masks" for tilesets.
 *
 * <p>Two more modules are optional: with the Characters module the module adds a character's engine values (walk and
 * run speed, foot box, emote offset) as an aspect and checks that the characters' rigs fit the engine; with the World
 * module it adds the engine's calendar as a preset and its weather as an input and a condition term; with the
 * Cutscenes module it adds the export of a scene as the engine plays it, with the engine's picture size. Without any of
 * them, the module loads as before.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Glazz2dOnMaps
 * @see Glazz2dOnCharacters
 * @see Glazz2dOnWorld
 * @see Glazz2dOnCutscenes
 */
public final class Glazz2dModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.glazz2d");

    /**
     * The payload of a tile's collision mask.
     */
    @NotNull
    public static final PayloadType MASK = PayloadType.of(ID, "mask");

    /**
     * The payload of a character's engine values: its walk and run speed, its foot box and its emote offset.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final PayloadType ENGINE = PayloadType.of(ID, "engine");

    /**
     * The document type of the engine's data files beside its maps, such as {@code seasons.json}.
     */
    @NotNull
    public static final DocumentType<EngineFile> DATA_FILE = DocumentType.of(ID, "data-file", EngineFile.class);

    /**
     * The Map module's id, named by its text so that defining the module never loads the Map module's API.
     */
    @NotNull
    private static final String MAPS = "core.map";

    /**
     * The Characters module's id, named by its text so that defining the module never loads its API.
     */
    @NotNull
    private static final String CHARACTERS = "core.npc";

    /**
     * The World module's id, named by its text so that defining the module never loads its API.
     */
    @NotNull
    private static final String WORLD = "core.world";

    /**
     * The Translation module's id, named by its text so that defining the module never loads its API.
     */
    @NotNull
    private static final String TRANSLATION = "core.translation";

    /**
     * The Cutscenes module's id, named by its text so that defining the module never loads its API.
     */
    @NotNull
    private static final String CUTSCENES = "core.cutscene";

    /**
     * Creates the module.
     */
    public Glazz2dModule() {
        // Stateless.
    }

    /**
     * Declares the module, its payloads, its integrations with the Map, Characters, World and Cutscenes modules and
     * its release notes.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Glazz2D")
                .description("The Glazz2D engine's collision, world export and map contract")
                .description("de", "Kollision, Welt-Export und Kartenvertrag der Glazz2D-Engine")
                .description("ja", "Glazz2D エンジンの当たり判定、ワールド書き出し、マップ仕様")
                .icon("gamepad-2");
        module.payload(MASK, MaskData.CURRENT, new MaskData());
        module.payload(ENGINE, EngineData.CURRENT, new EngineData());
        module.document(DATA_FILE)
                .displayName("Engine data file")
                .displayName("de", "Datendatei der Engine")
                .displayName("ja", "エンジンのデータファイル")
                .description("A data file of the engine beside its maps, such as the seasons or the weather")
                .description("de", "Eine Datendatei der Engine neben ihren Karten, wie Jahreszeiten oder Wetter")
                .description("ja", "マップの隣にあるエンジンのデータファイル（季節や天気など）")
                .codec(EngineFile.CODEC)
                .data(FileData.CURRENT, new FileData())
                .initial(EngineFile::empty)
                .format(new EngineFileFormat());
        final ModuleId maps = ModuleId.of(MAPS);
        module.dependsOn(maps, "^0.1")
                .integration(maps, () -> new Glazz2dOnMaps());
        final ModuleId characters = ModuleId.of(CHARACTERS);
        module.optionalDependency(characters, "^0.1")
                .integration(characters, () -> new Glazz2dOnCharacters());
        final ModuleId world = ModuleId.of(WORLD);
        module.optionalDependency(world, "^0.1")
                .integration(world, () -> new Glazz2dOnWorld());
        final ModuleId cutscenes = ModuleId.of(CUTSCENES);
        module.optionalDependency(cutscenes, "^0.1")
                .integration(cutscenes, () -> new Glazz2dOnCutscenes());
        module.optionalDependency(ModuleId.of(TRANSLATION), "^0.1");
        Glazz2dAgent.declare(module);
        Glazz2dReleases.declare(module);
    }

    /**
     * Names the module.
     *
     * @return {@code Glazz2dModule[core.glazz2d]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dModule[" + ID.value() + "]";
    }

    /**
     * The data versions of the engine's data files.
     *
     * <p>Version 1 keeps a file's text as it was read. Its fixes come with version 2.
     *
     * <p>Instances are stateless and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class FileData implements DataFixerBootstrap {

        /**
         * The current data version of a data file.
         */
        @NotNull
        public static final DataVersion CURRENT = new DataVersion(1);

        /**
         * Creates the bootstrap.
         */
        public FileData() {
            // No state: the bootstrap only registers the schema.
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes: version 1 is the first.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Version 1 is the first; fixes come with version 2.
        }
    }

    /**
     * The data versions of the collision mask payload.
     *
     * <p>Version 1 is a mask of one tile: a kind of ground and one row of {@code #} and {@code .} per pixel
     * row. Its fixes come with version 2.
     *
     * <p>Instances are stateless and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class MaskData implements DataFixerBootstrap {

        /**
         * The current data version of a mask.
         */
        @NotNull
        public static final DataVersion CURRENT = new DataVersion(1);

        /**
         * Creates the bootstrap.
         */
        public MaskData() {
            // No state: the bootstrap only registers the schema.
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes: version 1 is the first.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Version 1 is the first; fixes come with version 2.
        }
    }

    /**
     * The data versions of a character's engine values.
     *
     * <p>Version 1 is an object of the walk and run speed in pixels per second, the foot box's width and height and
     * the emote offset in pixels, each optional. Its fixes come with version 2.
     *
     * <p>Instances are stateless and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class EngineData implements DataFixerBootstrap {

        /**
         * The current data version of the engine values.
         */
        @NotNull
        public static final DataVersion CURRENT = new DataVersion(1);

        /**
         * Creates the bootstrap.
         */
        public EngineData() {
            // No state: the bootstrap only registers the schema.
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes: version 1 is the first.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Version 1 is the first; fixes come with version 2.
        }
    }
}
