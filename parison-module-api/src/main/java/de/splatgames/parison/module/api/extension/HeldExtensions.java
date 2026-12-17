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

package de.splatgames.parison.module.api.extension;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The extensions of {@link Extensions#from(java.util.Collection)}: a fixed list of contributions, already in the order
 * {@link Extensions#of(ExtensionPoint)} returns them.
 *
 * <p>Instances are immutable and thread-safe as far as the contributions are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeldExtensions implements Extensions {

    /**
     * The contributions, ordered by contributor id and otherwise as given.
     */
    @NotNull
    private final List<Contributed<?>> held;

    /**
     * Creates the extensions.
     *
     * @param held the contributions in their final order; copied
     */
    HeldExtensions(@NotNull final List<Contributed<?>> held) {
        this.held = List.copyOf(held);
    }

    /**
     * Lists the held contributions to the point.
     *
     * @param <T>   the type of the point
     * @param point the point
     * @return the contributions to a point equal to {@code point}, in order
     * @throws NullPointerException if {@code point} is {@code null}
     */
    @NotNull
    @Override
    @SuppressWarnings("unchecked")
    public <T> List<Contributed<T>> of(@NotNull final ExtensionPoint<T> point) {
        Objects.requireNonNull(point, "point");
        return this.held.stream().filter(contribution -> contribution.point().equals(point))
                .map(contribution -> (Contributed<T>) contribution).toList();
    }

    /**
     * Describes the extensions by their contributions.
     *
     * @return for example {@code Extensions[Contributed[acme.maps/spawn-kinds@1 by acme.npc]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Extensions" + this.held;
    }
}
