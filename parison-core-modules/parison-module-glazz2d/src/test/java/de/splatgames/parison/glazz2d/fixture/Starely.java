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
package de.splatgames.parison.glazz2d.fixture;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;

/**
 * Starely's checkout as the corpus of the module's tests, read only, and the project the tests build around a map:
 * the Map module with its service, and this module's contributions.
 *
 * <p>Starely is found at the system property {@code starely.map} (its {@code map} folder) or in a folder named
 * {@code starely} above the working directory. A test that needs it is skipped with a message when it is absent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Starely {

    /**
     * Starely's map folder, which may not exist.
     */
    @NotNull
    public static final Path MAP = locate();

    /**
     * The Map module, as the server defines it.
     */
    @NotNull
    public static final ModuleDefinition MAPS = ModuleTester.of(MapModule.class).definition();

    /**
     * This module's integration with the Map module.
     */
    @NotNull
    public static final IntegrationOutcome GLAZZ =
            ModuleTester.of(Glazz2dModule.class).integrate(ModulePresence.of(MAPS));

    /**
     * Not instantiated.
     */
    private Starely() {
    }

    /**
     * Returns a file of Starely's map folder, skipping the test when it is not there.
     *
     * @param relative the path below the map folder
     * @return the path
     */
    @NotNull
    public static Path require(@NotNull final String relative) {
        final Path path = MAP.resolve(relative);
        Assumptions.assumeTrue(Files.exists(path), "Starely's checkout is not here, so the comparison with its files "
                + "is skipped: " + path + " (set -Dstarely.map to its map folder)");
        return path;
    }

    /**
     * Reads Starely's master map through the Map module's TMX format.
     *
     * @return the map
     */
    @NotNull
    public static TileMap master() {
        return ModuleTester.of(MapModule.class).importFile(MapApi.MAP, "Map - Sonnenbach.tmx",
                bytes(require("Map - Sonnenbach.tmx")), FormatContext.empty());
    }

    /**
     * Reads Starely's world file through the Map module's world format.
     *
     * @return the world
     */
    @NotNull
    public static World world() {
        return ModuleTester.of(MapModule.class).importFile(MapApi.WORLD, "sonnenbach.world",
                bytes(require("sonnenbach.world")), FormatContext.empty());
    }

    /**
     * Builds the context an export of a project's documents writes with: the documents, this module's contributions,
     * and the Map module's service, called by this module.
     *
     * @param documents the project's documents
     * @return the context
     */
    @NotNull
    public static FormatContext project(@NotNull final List<ProjectDocument<?>> documents) {
        final ProjectDocuments project = ProjectDocuments.of(documents);
        final Extensions extensions = Extensions.from(GLAZZ.contributions());
        final ServiceCall call = ServiceCall.of("p1", new ServiceCaller("person-1", Glazz2dModule.ID), project,
                extensions);
        return FormatContext.of(extensions, project, Services.of(call, MAPS.services()));
    }

    /**
     * Returns one of the formats this module contributes.
     *
     * @param <T>  the content type
     * @param type the document type's value type
     * @param name the format's name
     * @return the format
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public static <T> DocumentFormat<T> format(@NotNull final Class<T> type, @NotNull final String name) {
        for (final ContributedFormat<?> format : GLAZZ.formats()) {
            if (format.format().name().equals(name) && format.type().valueType().equals(type)) {
                return (DocumentFormat<T>) format.format();
            }
        }
        throw new AssertionError("No contributed format " + name);
    }

    /**
     * Reads a file.
     *
     * @param path the file
     * @return its bytes
     */
    @NotNull
    public static byte[] bytes(@NotNull final Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns the id of the module the tests call the service as.
     *
     * @return {@code core.glazz2d}
     */
    @NotNull
    public static ModuleId caller() {
        return Glazz2dModule.ID;
    }

    /**
     * Finds Starely's map folder.
     *
     * @return the folder, which may not exist
     */
    @NotNull
    private static Path locate() {
        final String property = System.getProperty("starely.map");
        if (property != null) {
            return Path.of(property);
        }
        for (Path directory = Path.of("").toAbsolutePath(); directory != null; directory = directory.getParent()) {
            final Path candidate = directory.resolve("starely").resolve("map");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return Path.of("starely", "map");
    }
}
