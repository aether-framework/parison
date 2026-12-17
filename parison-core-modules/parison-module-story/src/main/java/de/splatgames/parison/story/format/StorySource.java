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

package de.splatgames.parison.story.format;

import de.splatgames.parison.story.api.reading.Reading;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Everything a file is written from. Two equal sources give the same file.
 *
 * @param reading       the story as the person who exports it may see it
 * @param unreadStories how many story documents are there that could not be read
 * @param unreadPoints  how many points are there that could not be read
 * @param unreadArcs    how many arcs are there that could not be read
 * @param changed       the day each point was last changed, by the id of the point; empty if nobody told
 * @author Erik Pförtner
 * @since 0.1.0
 */
record StorySource(@NotNull Reading reading,
                   int unreadStories,
                   int unreadPoints,
                   int unreadArcs,
                   @NotNull @Unmodifiable Map<String, LocalDate> changed) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component, a key or a value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    StorySource {
        Objects.requireNonNull(reading, "reading");
        changed = Map.copyOf(changed);
    }

    /**
     * Returns the source of a story of which everything could be read.
     *
     * @param reading the story
     * @return the source, without days
     */
    @NotNull
    static StorySource of(@NotNull final Reading reading) {
        return new StorySource(reading, 0, 0, 0, Map.of());
    }

    /**
     * Tells whether what is missing in the reading is missing in the story as well.
     *
     * @return whether there is a story and nothing is there that could not be read
     */
    boolean isWhole() {
        return this.reading.story().isPresent() && this.unreadStories == 0 && this.unreadPoints == 0
                && this.unreadArcs == 0;
    }
}
