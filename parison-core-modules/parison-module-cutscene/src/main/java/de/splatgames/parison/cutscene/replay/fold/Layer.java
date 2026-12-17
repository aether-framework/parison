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

package de.splatgames.parison.cutscene.replay.fold;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The moment a scene is at, and below it the moments its open memories go back to.
 *
 * @param moment what is true now
 * @param also   what else may be true of things nothing reads any more, where several ways became one; the moment's
 *               own value is among them
 * @param below  the moment outside the memory, or {@code null} outside of every memory
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Layer(@NotNull SceneMoment moment, @NotNull Map<Thing, Set<Optional<Object>>> also, @Nullable Layer below) {

    /**
     * Checks and copies the components.
     *
     * @throws NullPointerException if {@code moment} or {@code also} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    Layer {
        Objects.requireNonNull(moment, "moment");
        also = also.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(also));
    }

    /**
     * Returns the layer with a changed moment.
     *
     * @param change what happens to the moment
     * @return the layer; what is below stays
     */
    @NotNull
    Layer with(@NotNull final UnaryOperator<SceneMoment> change) {
        return new Layer(change.apply(this.moment), this.also, this.below);
    }

    /**
     * Returns the layer after things were set, on every way alike.
     *
     * @param things the things
     * @return the layer with one value for each of them
     */
    @NotNull
    Layer settled(@NotNull final List<Thing> things) {
        if (this.also.isEmpty() || things.stream().noneMatch(this.also::containsKey)) {
            return this;
        }
        final Map<Thing, Set<Optional<Object>>> rest = new LinkedHashMap<>(this.also);
        things.forEach(rest::remove);
        return new Layer(this.moment, rest, this.below);
    }

    /**
     * Returns everything that may be true of a thing.
     *
     * @param thing the thing
     * @return its possible values, at least one
     */
    @NotNull
    Set<Optional<Object>> values(@NotNull final Thing thing) {
        final Set<Optional<Object>> several = this.also.get(thing);
        return several == null ? Set.of(this.moment.value(thing)) : several;
    }

    /**
     * Returns the layer outside of every memory.
     *
     * @return the lowest layer
     */
    @NotNull
    Layer bottom() {
        Layer lowest = this;
        while (lowest.below != null) {
            lowest = lowest.below;
        }
        return lowest;
    }
}
