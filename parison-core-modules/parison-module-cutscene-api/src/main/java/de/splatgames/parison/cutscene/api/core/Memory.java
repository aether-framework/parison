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

package de.splatgames.parison.cutscene.api.core;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link CoreSteps#MEMORY} stores: what is different while the steps inside its outcome {@value #INSIDE} play.
 *
 * <p>After the last step inside, everything is as it was before: flags, variables, facts, the time, the map, where
 * everybody stands, how they look and the camera; sounds started inside stop. Only what a {@link Changes} step that
 * {@linkplain Changes#lasts() lasts} changed stays.
 *
 * @param name    what the writers call it, such as "Before the fire"
 * @param world   the time, the flags and the variables inside; empty for as outside
 * @param map     the map it plays on; empty for the same
 * @param variant the values of the map's variants, by the key of the dimension, such as
 *                {@code {"era": "past"}}
 * @param looks   the key of the look somebody has inside, by the id of the cast member
 * @param places  where somebody stands when it starts, by the id of the cast member; everybody else
 *                stands where they stood
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Memory(@NotNull Optional<String> name,
                     @NotNull Optional<WorldOverride> world,
                     @NotNull Optional<DocumentRef> map,
                     @NotNull @Unmodifiable Map<String, String> variant,
                     @NotNull @Unmodifiable Map<String, String> looks,
                     @NotNull @Unmodifiable Map<String, Spot> places) {

    /**
     * The id of the outcome that holds the steps of the memory.
     */
    @NotNull
    public static final String INSIDE = "inside";

    /**
     * Checks the components, and copies the maps.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Memory {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(map, "map");
        variant = Map.copyOf(variant);
        looks = Map.copyOf(looks);
        places = Map.copyOf(places);
    }
}
