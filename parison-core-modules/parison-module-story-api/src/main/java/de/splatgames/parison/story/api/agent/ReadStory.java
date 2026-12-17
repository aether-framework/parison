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

package de.splatgames.parison.story.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link StoryAgents#STORY_READ} reads.
 *
 * <p>Without {@code only} the answer holds the beginning of every list. A list that does not fit is read on with
 * {@code only} and {@code skip}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param language the language of the shipped questions and of the hints; English if absent or unknown. The author's
 *                 own texts are always as written.
 * @param only     the one list to read; absent for the beginning of all of them
 * @param skip     how many entries of that list to leave out from the start; absent for none
 * @param limit    the most entries of each list; absent for as many as fit
 * @param thread   the id of a thread the listed points belong to; absent for any
 * @param part     the id of the part the listed points stand in; absent for any
 * @param person   the id of a character's document who is in the listed points; absent for anybody
 * @param flag     the key of a flag the listed points set or need; absent for any
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadStory(
        @ToolField(value = "Language of the shipped questions and of the hints: en, de or ja; English if absent. "
                + "The author's own texts are always as written", example = "de", maxLength = 35)
        @NotNull Optional<String> language,
        @ToolField("The one list to read, for the entries that follow; absent for the beginning of every list")
        @NotNull Optional<Section> only,
        @ToolField(value = "How many entries to leave out from the start of the list that only names", min = 0,
                max = 1_000_000)
        @NotNull Optional<Integer> skip,
        @ToolField(value = "The most entries of each list; absent for as many as fit", min = 1, max = 10_000)
        @NotNull Optional<Integer> limit,
        @ToolField(value = "List only points of this thread: its id as this tool returned it", maxLength = 128)
        @NotNull Optional<String> thread,
        @ToolField(value = "List only points in this part: its id as this tool returned it", maxLength = 128)
        @NotNull Optional<String> part,
        @ToolField(value = "List only points this character is in: the id of the character's document",
                maxLength = 128)
        @NotNull Optional<String> person,
        @ToolField(value = "List only points that set or need this flag: its key as this tool returned it",
                maxLength = 1_000)
        @NotNull Optional<String> flag) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReadStory {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(only, "only");
        Objects.requireNonNull(skip, "skip");
        Objects.requireNonNull(limit, "limit");
        Objects.requireNonNull(thread, "thread");
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(flag, "flag");
    }

    /**
     * A list of {@link FoundStory}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Section {

        /**
         * The parts of the story's shape.
         */
        PARTS,

        /**
         * The threads.
         */
        THREADS,

        /**
         * Everybody who is in a point or has an arc.
         */
        PEOPLE,

        /**
         * The flags the points set or need.
         */
        FLAGS,

        /**
         * The ids of the points.
         */
        POINTS,

        /**
         * What the author may want to look at.
         */
        HINTS
    }
}
