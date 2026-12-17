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


package de.splatgames.parison.server.content.reference.service;

import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a document lost when its references were pointed at new ids, for the person who imports it.
 *
 * @param pinLost whether a reference that pinned a revision now follows the new file, which does not hold the revision
 * @param left    the old ids of files and documents the document still names, because the module that knows its
 *                references failed or is missing and the id is inside a longer text or a field's name; in no
 *                particular order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceIndex
 */
public record RemapLosses(boolean pinLost, @NotNull @Unmodifiable Set<String> left) {

    /**
     * Copies the ids.
     *
     * @throws NullPointerException if {@code left} is {@code null} or contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RemapLosses {
        left = Set.copyOf(Objects.requireNonNull(left, "left"));
    }

    /**
     * Tells whether there is nothing to say.
     *
     * @return {@code true} if every pin held and no old id is left
     */
    public boolean isEmpty() {
        return !this.pinLost && this.left.isEmpty();
    }
}
