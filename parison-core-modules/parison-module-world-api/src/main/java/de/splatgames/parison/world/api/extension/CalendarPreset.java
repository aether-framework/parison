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

package de.splatgames.parison.world.api.extension;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.settings.VariantBinding;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A whole calendar a module offers to start from, such as an engine's day from 05:00 to 29:00 with four seasons.
 *
 * <p>A person picks a preset in the world settings, which copies its calendar, its clock rate included; the project
 * keeps its own copy and changes to the preset never reach it. A preset may also bring variant bindings, such as an
 * engine's {@code season} dimension bound to the period and its {@code weather} to a situation input; applying the
 * preset adds each binding whose dimension the project does not bind yet and leaves the project's own bindings as they
 * are:
 * {@snippet lang=java :
 * CalendarPreset preset = new CalendarPreset("farm", LocalizedText.of("Farm", Map.of()), calendar, List.of(
 *         new VariantBinding("season", VariantSource.PERIOD, Optional.empty())));
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name     the preset's name, unique among the contributor's presets, valid by
 *                 {@link ExtensionPoint#isValidName(String)}
 * @param title    what people read
 * @param calendar the calendar
 * @param bindings the variant bindings applying the preset offers, at most one per dimension; empty for none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.world.api.WorldApi#CALENDAR_PRESETS
 */
public record CalendarPreset(@NotNull String name,
                             @NotNull LocalizedText title,
                             @NotNull Calendar calendar,
                             @NotNull @Unmodifiable List<VariantBinding> bindings) {

    /**
     * Validates the components and copies the bindings.
     *
     * @throws NullPointerException     if a component or a binding is {@code null}
     * @throws IllegalArgumentException if the name is not valid or two bindings share a dimension
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CalendarPreset {
        Names.require(name, "calendar preset");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(calendar, "calendar");
        bindings = List.copyOf(bindings);
        final Set<String> dimensions = new HashSet<>();
        for (final VariantBinding binding : bindings) {
            if (!dimensions.add(binding.dimension())) {
                throw new IllegalArgumentException("A preset binds the dimension \"" + binding.dimension()
                        + "\" once");
            }
        }
    }

    /**
     * Creates a preset that brings a calendar and no variant bindings.
     *
     * @param name     the preset's name, valid by {@link ExtensionPoint#isValidName(String)}
     * @param title    what people read
     * @param calendar the calendar
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the name is not valid
     * @since 0.1.0
     */
    public CalendarPreset(@NotNull final String name,
                          @NotNull final LocalizedText title,
                          @NotNull final Calendar calendar) {
        this(name, title, calendar, List.of());
    }
}
