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

package de.splatgames.parison.map.api.world;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonMember;
import de.splatgames.parison.map.api.form.JsonValue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A world, the content of a document of the type {@link MapApi#WORLD}: maps placed beside each other, Tiled's
 * {@code .world} file.
 *
 * <p>Each map of the world is a map document of its own, placed at a position in pixels. Tiled's patterns, which
 * place every map whose file name matches a regular expression, are kept as written.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param maps                 the maps, in the order written
 * @param patterns             the patterns, as written
 * @param onlyShowAdjacentMaps whether Tiled shows only the maps beside the one open, if written
 * @param type                 the file's type, {@code world}, if written
 * @param unknown              the members of the file's object the reader does not know
 * @param form                 how the file wrote its object, where that is not Tiled's way
 * @param file                 how the file was laid out as a whole
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorldMap
 */
public record World(@NotNull @Unmodifiable List<WorldMap> maps,
                    @NotNull @Unmodifiable List<JsonValue> patterns,
                    @NotNull Optional<Boolean> onlyShowAdjacentMaps,
                    @NotNull Optional<String> type,
                    @NotNull @Unmodifiable List<JsonMember> unknown,
                    @NotNull Optional<JsonForm> form,
                    @NotNull FileForm file) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public World {
        maps = List.copyOf(maps);
        patterns = List.copyOf(patterns);
        Objects.requireNonNull(onlyShowAdjacentMaps, "onlyShowAdjacentMaps");
        Objects.requireNonNull(type, "type");
        unknown = List.copyOf(unknown);
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(file, "file");
    }

    /**
     * Returns the content of a new world: no maps, of the type {@code world}.
     *
     * @return the world
     */
    @NotNull
    @Contract(pure = true)
    public static World empty() {
        return new World(List.of(), List.of(), Optional.of(Boolean.FALSE), Optional.of("world"), List.of(),
                Optional.empty(), FileForm.JSON);
    }
}
