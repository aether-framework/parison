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

package de.splatgames.parison.map.tiled;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.tiled.json.WorldJson;
import de.splatgames.parison.map.tiled.xml.XmlIn;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A world as Tiled's {@code .world} file.
 *
 * <p>The file is JSON as Tiled writes it; a file read is written back byte for byte. A map's file name is resolved
 * to the map document the same import creates and written as the path to it; a name that finds no map keeps its text.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldFormat implements DocumentFormat<World> {

    /**
     * The path of the one file the format writes.
     */
    @NotNull
    public static final String FILE = "world.world";

    /**
     * Creates the format.
     */
    public WorldFormat() {
        // Stateless.
    }

    /**
     * Returns the format's name.
     *
     * @return {@code world}
     */
    @NotNull
    @Override
    public String name() {
        return "world";
    }

    /**
     * Returns the name people see.
     *
     * @return {@code Tiled world}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Tiled world";
    }

    /**
     * Returns the name people see in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Tiled-Welt", "ja", "Tiled ワールド");
    }

    /**
     * Describes the format.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("One file that places maps beside each other, as Tiled opens it");
    }

    /**
     * Writes a world without a view of the project, keeping every path as it was read.
     *
     * @param content the world
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final World content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes a world, with paths to the maps where the export places them.
     *
     * @param content the world
     * @param context the export's documents
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final World content, @NotNull final FormatContext context) {
        return FileSet.builder().add(FILE, WorldJson.write(content, Io.of(context, ""))).build();
    }

    /**
     * Returns the one file the format writes.
     *
     * @return {@code world.world}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(FILE);
    }

    /**
     * Tells that the format reads its files back.
     *
     * @return {@code true}
     */
    @Override
    public boolean canRead() {
        return true;
    }

    /**
     * Recognizes {@code .world} files that hold JSON.
     *
     * @return the recognition
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("world").sniff(head -> head.text().stripLeading()
                .replace("﻿", "").startsWith("{")));
    }

    /**
     * Reads a world without a view of the project: file names name no documents.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @return the world, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<World> read(@NotNull final FileSet files, @NotNull final World current) {
        return this.read(files, current, FormatContext.empty());
    }

    /**
     * Reads a world, resolving its file names with the project's documents.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @param context the project's documents, from the place of the file
     * @return the world, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<World> read(@NotNull final FileSet files,
                                  @NotNull final World current,
                                  @NotNull final FormatContext context) {
        final byte[] bytes = files.bytes(FILE);
        if (bytes == null) {
            return DataResult.error("The file " + FILE + " is missing");
        }
        try {
            return DataResult.success(WorldJson.read(XmlIn.utf8(bytes), Io.of(context, "")));
        } catch (final TiledException | IllegalArgumentException exception) {
            return DataResult.error(FILE + ": " + exception.getMessage());
        }
    }

    /**
     * Reads a world brought into a project, resolving its file names to the maps the import creates.
     *
     * @param files   the one file
     * @param initial the content of a new world
     * @param context the import's documents
     * @return the world, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<World> readNew(@NotNull final FileSet files,
                                     @NotNull final World initial,
                                     @NotNull final FormatContext context) {
        return this.read(files, initial, context);
    }

    /**
     * Reads a world brought into a project without a view of the project.
     *
     * @param files   the one file
     * @param initial the content of a new world
     * @return the world, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<World> readNew(@NotNull final FileSet files, @NotNull final World initial) {
        return this.read(files, initial, FormatContext.empty());
    }
}
