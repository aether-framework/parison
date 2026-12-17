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

package de.splatgames.parison.world.api.settings;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Ties a map's variant dimension to the situation, so maps follow the game's state: the dimension {@code season}
 * follows the season, {@code weather} follows the weather input, {@code festival} follows a flag.
 *
 * <p>The world turns a situation into the maps' variant values with these bindings; a binding whose source the
 * situation does not have leaves its dimension at the base variant.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param dimension the map's variant dimension, not blank, at most {@value #MAX_DIMENSION_LENGTH} characters
 * @param source    where the value comes from
 * @param name      the input's id ({@code <module id>/<name>}) for {@link VariantSource#INPUT}, the flag's stable
 *                  id for {@link VariantSource#FLAG}, empty otherwise
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record VariantBinding(@NotNull String dimension, @NotNull VariantSource source, @NotNull Optional<String> name) {

    /**
     * The longest dimension name.
     */
    public static final int MAX_DIMENSION_LENGTH = 64;

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the dimension is blank or too long, or the name is missing, present or
     *                                  malformed for the source
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VariantBinding {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(name, "name");
        if (dimension.isBlank() || dimension.length() > MAX_DIMENSION_LENGTH) {
            throw new IllegalArgumentException("A variant dimension has 1 to " + MAX_DIMENSION_LENGTH
                    + " characters, unlike \"" + dimension + "\"");
        }
        switch (source) {
            case PERIOD, WEEKDAY -> {
                if (name.isPresent()) {
                    throw new IllegalArgumentException("A binding to the " + source + " names nothing else");
                }
            }
            case INPUT -> {
                if (name.filter(Condition.Term::isValidId).isEmpty()) {
                    throw new IllegalArgumentException("A binding to an input names it as <module id>/<name>");
                }
            }
            case FLAG -> {
                if (name.filter(StableIds::isValid).isEmpty()) {
                    throw new IllegalArgumentException("A binding to a flag names its stable id");
                }
            }
        }
    }
}
