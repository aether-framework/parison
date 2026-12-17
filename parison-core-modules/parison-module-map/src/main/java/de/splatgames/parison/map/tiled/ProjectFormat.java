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
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.tiled.json.ProjectJson;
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
 * A project's custom types as Tiled's {@code .tiled-project} file.
 *
 * <p>The file is JSON as Tiled writes it; a file read is written back byte for byte, its folders, commands and
 * settings included, which Parison keeps but does not use.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProjectFormat implements DocumentFormat<ProjectTypes> {

    /**
     * The path of the one file the format writes.
     */
    @NotNull
    public static final String FILE = "project.tiled-project";

    /**
     * Creates the format.
     */
    public ProjectFormat() {
        // Stateless.
    }

    /**
     * Returns the format's name.
     *
     * @return {@code tiled-project}
     */
    @NotNull
    @Override
    public String name() {
        return "tiled-project";
    }

    /**
     * Returns the name people see.
     *
     * @return {@code Tiled project types}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Tiled project types";
    }

    /**
     * Returns the name people see in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Tiled-Projekttypen", "ja", "Tiled プロジェクトの型");
    }

    /**
     * Describes the format.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("The custom classes and enums of a Tiled project, in its project file");
    }

    /**
     * Writes the types without a view of the project.
     *
     * @param content the types
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ProjectTypes content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes the types.
     *
     * @param content the types
     * @param context the export's documents, which the types do not need
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ProjectTypes content, @NotNull final FormatContext context) {
        return FileSet.builder().add(FILE, ProjectJson.write(content)).build();
    }

    /**
     * Returns the one file the format writes.
     *
     * @return {@code project.tiled-project}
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
     * Recognizes {@code .tiled-project} files that hold JSON.
     *
     * @return the recognition
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("tiled-project").sniff(head -> head.text().stripLeading()
                .replace("﻿", "").startsWith("{")));
    }

    /**
     * Reads the types without a view of the project.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @return the types, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<ProjectTypes> read(@NotNull final FileSet files, @NotNull final ProjectTypes current) {
        return this.read(files, current, FormatContext.empty());
    }

    /**
     * Reads the types.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @param context the project's documents, which the types do not need
     * @return the types, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<ProjectTypes> read(@NotNull final FileSet files,
                                  @NotNull final ProjectTypes current,
                                  @NotNull final FormatContext context) {
        final byte[] bytes = files.bytes(FILE);
        if (bytes == null) {
            return DataResult.error("The file " + FILE + " is missing");
        }
        try {
            return DataResult.success(ProjectJson.read(XmlIn.utf8(bytes)));
        } catch (final TiledException | IllegalArgumentException exception) {
            return DataResult.error(FILE + ": " + exception.getMessage());
        }
    }

    /**
     * Reads types brought into a project.
     *
     * @param files   the one file
     * @param initial the content of a new types document
     * @param context the import's documents, which the types do not need
     * @return the types, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<ProjectTypes> readNew(@NotNull final FileSet files,
                                     @NotNull final ProjectTypes initial,
                                     @NotNull final FormatContext context) {
        return this.read(files, initial, context);
    }

    /**
     * Reads types brought into a project without a view of the project.
     *
     * @param files   the one file
     * @param initial the content of a new types document
     * @return the types, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<ProjectTypes> readNew(@NotNull final FileSet files, @NotNull final ProjectTypes initial) {
        return this.read(files, initial, FormatContext.empty());
    }
}
