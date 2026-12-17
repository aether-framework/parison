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

package de.splatgames.parison.module.api.parts.object;

import de.splatgames.parison.module.api.parts.Anchored;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One live edit of an object, as an {@link ObjectRule} sees it before it is applied: the object before and after.
 *
 * <p>A creation has no object before, a deletion none after; an update or a move has both.
 *
 * @param <O>    the Java type of the objects
 * @param layer  the layer of the object
 * @param id     the object's stable id
 * @param before the object as stored, or {@code null} for a creation
 * @param after  the object as it would be stored, or {@code null} for a deletion
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectRule
 */
public record ObjectEdit<O extends Anchored>(@NotNull String layer,
                                             @NotNull String id,
                                             @Nullable O before,
                                             @Nullable O after) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if {@code layer} or {@code id} is {@code null}
     * @throws IllegalArgumentException if neither object is present
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ObjectEdit {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(id, "id");
        if (before == null && after == null) {
            throw new IllegalArgumentException("An object edit has the object before, after, or both");
        }
    }

    /**
     * Tells whether the edit creates the object.
     *
     * @return {@code true} if there is no object before
     */
    @Contract(pure = true)
    public boolean creates() {
        return this.before == null;
    }

    /**
     * Tells whether the edit deletes the object.
     *
     * @return {@code true} if there is no object after
     */
    @Contract(pure = true)
    public boolean deletes() {
        return this.after == null;
    }
}
