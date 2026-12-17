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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A value of the game's state that a module adds to the situation conditions are evaluated in, such as the weather:
 * one of a few choices, picked in the time control beside the clock and the weekday.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name    the input's name, unique among the contributor's inputs, valid by
 *                {@link de.splatgames.parison.module.api.extension.ExtensionPoint#isValidName(String)}
 * @param title   what people read
 * @param choices the choices by their value, in the order people pick them; at least one, the values valid names
 * @param initial the choice the time control starts with; one of {@code choices}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.world.api.WorldApi#SITUATION_INPUTS
 */
public record SituationInput(@NotNull String name,
                             @NotNull LocalizedText title,
                             @NotNull @Unmodifiable Map<String, LocalizedText> choices,
                             @NotNull String initial) {

    /**
     * Validates and copies the components, keeping the order of the choices.
     *
     * @throws NullPointerException     if a component or a key or value of {@code choices} is {@code null}
     * @throws IllegalArgumentException if the name or a choice's value is not valid, there is no choice, or
     *                                  {@code initial} is not a choice
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SituationInput {
        Names.require(name, "situation input");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(choices, "choices");
        Objects.requireNonNull(initial, "initial");
        final Map<String, LocalizedText> copy = new LinkedHashMap<>();
        choices.forEach((value, text) -> copy.put(Names.require(value, "choice"), Objects.requireNonNull(text,
                "text")));
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("A situation input has at least one choice");
        }
        if (!copy.containsKey(initial)) {
            throw new IllegalArgumentException("The initial choice \"" + initial + "\" is not one of "
                    + copy.keySet());
        }
        choices = Collections.unmodifiableMap(copy);
    }
}
