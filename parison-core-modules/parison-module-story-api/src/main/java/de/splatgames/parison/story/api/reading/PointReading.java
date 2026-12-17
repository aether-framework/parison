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

package de.splatgames.parison.story.api.reading;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.story.api.point.PointContent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A point of the story with everything it refers to resolved.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param point   the point's document
 * @param title   the point's title, or the name of its document while it has none
 * @param content the point as it is stored
 * @param slot    the id of the slot it stands in; empty if it stands in none or the slot is gone
 * @param threads the ids of its threads that are still in the story, as the point lists them
 * @param people  who is there, every character once, as the point lists them
 * @param sets    the flags it sets, every flag once, as the point lists them
 * @param needs   the flags it needs, every flag once, as the point lists them
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PointReading(@NotNull DocumentRef point,
                           @NotNull String title,
                           @NotNull PointContent content,
                           @NotNull Optional<String> slot,
                           @NotNull @Unmodifiable List<String> threads,
                           @NotNull @Unmodifiable List<PersonName> people,
                           @NotNull @Unmodifiable List<FlagName> sets,
                           @NotNull @Unmodifiable List<FlagName> needs) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PointReading {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(slot, "slot");
        threads = List.copyOf(threads);
        people = List.copyOf(people);
        sets = List.copyOf(sets);
        needs = List.copyOf(needs);
    }

    /**
     * Tells whether something in the game is already planned for the point.
     *
     * @return {@code true} if the point names at least one document that brings it into the game
     */
    public boolean planned() {
        return !this.content.serves().isEmpty();
    }
}
