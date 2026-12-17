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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Points in the order they were asked for, as {@link StoryAgents#POINTS_READ} returns them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param points the points, at most {@value ReadPoints#LIMIT}
 * @param left   the ids of the points that did not fit into the answer
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FoundPoints(
        @ToolField("The points in the order of their ids in the call") @NotNull @Unmodifiable List<Point> points,
        @ToolField("Ids of the points that did not fit into this answer; read them with another call")
        @NotNull @Unmodifiable List<String> left) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoundPoints {
        points = List.copyOf(points);
        left = List.copyOf(left);
    }

    /**
     * A point.
     *
     * @param id      the id of the point's document
     * @param title   its title, or the name of its document while it has none
     * @param summary what happens; may be empty
     * @param state   the key of how settled it is
     * @param part    the id of the part it stands in; absent if it stands in none
     * @param threads the ids of its threads
     * @param people  who is there: the name of each character, or the id while there is none
     * @param sets    the keys of the flags it sets, or the id of a flag that cannot be read
     * @param needs   the keys of the flags it needs, or the id of a flag that cannot be read
     * @param notes   the notes
     * @param serves  the ids of the documents that bring it into the game
     * @param cut     whether a text ends early, marked with an ellipsis, or a list misses its last entries
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Point(
            @ToolField("Id of the point's document") @NotNull String id,
            @ToolField("Title, or the name of the document while it has none") @NotNull String title,
            @ToolField("What happens, as the author wrote it; may be empty") @NotNull String summary,
            @ToolField("How settled it is: idea, drafted or agreed") @NotNull String state,
            @ToolField("Id of the part it stands in; absent if it stands in none") @NotNull Optional<String> part,
            @ToolField("Ids of its threads") @NotNull @Unmodifiable List<String> threads,
            @ToolField("Who is there: names of the characters, or the id of one without a readable name")
            @NotNull @Unmodifiable List<String> people,
            @ToolField("Keys of the flags it sets, or the id of a flag that cannot be read")
            @NotNull @Unmodifiable List<String> sets,
            @ToolField("Keys of the flags it needs, or the id of a flag that cannot be read")
            @NotNull @Unmodifiable List<String> needs,
            @ToolField("The author's notes") @NotNull @Unmodifiable List<String> notes,
            @ToolField("Ids of the documents that bring it into the game, such as a conversation")
            @NotNull @Unmodifiable List<String> serves,
            @ToolField("Whether a long text ends early, marked with an ellipsis, or a long list misses its last "
                    + "entries; document_read with a path such as /summary returns it whole") boolean cut) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Point {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(summary, "summary");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(part, "part");
            threads = List.copyOf(threads);
            people = List.copyOf(people);
            sets = List.copyOf(sets);
            needs = List.copyOf(needs);
            notes = List.copyOf(notes);
            serves = List.copyOf(serves);
        }
    }
}
