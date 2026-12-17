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
import de.splatgames.parison.story.api.reading.Counts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The story without what happens in its points, as {@link StoryAgents#STORY_READ} returns it.
 *
 * <p>Each list holds as many entries as fit, in the order {@link de.splatgames.parison.story.api.reading.Reading}
 * gives them; {@code more} tells how many follow. A text that is too long ends with an ellipsis.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param story   the id of the story's document; absent if there is none the caller may read
 * @param counts  how much of everything there is, whatever the lists hold
 * @param about   what the story is about; absent if only one list was asked for
 * @param parts   the parts of the chosen shape with their questions and answers
 * @param threads the threads
 * @param people  everybody who is in a point or has an arc
 * @param flags   the flags the points set or need
 * @param points  the ids of the points in story order, narrowed as asked
 * @param order   the version of the story order, over every point the caller may read
 * @param hints   what the author may want to look at
 * @param more    how many entries of each list follow
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FoundStory(
        @ToolField("Id of the story's document; absent if there is none you may read")
        @NotNull Optional<String> story,
        @ToolField("How much of everything there is, whatever the lists below hold")
        @NotNull Counts counts,
        @ToolField("What the story is about; absent if only one list was asked for")
        @NotNull Optional<About> about,
        @ToolField("The parts of the chosen shape in order, with their questions and answers")
        @NotNull @Unmodifiable List<Part> parts,
        @ToolField("The threads that run through the story")
        @NotNull @Unmodifiable List<Strand> threads,
        @ToolField("Everybody who is in a point or has an arc")
        @NotNull @Unmodifiable List<Person> people,
        @ToolField("The flags the points set or need")
        @NotNull @Unmodifiable List<Flag> flags,
        @ToolField("Ids of the points in story order, for points_read; only those of the thread, part, person or "
                + "flag that was asked for")
        @NotNull @Unmodifiable List<String> points,
        @ToolField("The version of the story order over every point you may read, whatever the list above holds; "
                + "points_move needs it")
        @NotNull String order,
        @ToolField("Things the author may want to look at. None is a mistake, and an open question is not listed")
        @NotNull @Unmodifiable List<Hint> hints,
        @ToolField("How many entries of each list follow; read them with only and skip")
        @NotNull More more) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoundStory {
        Objects.requireNonNull(story, "story");
        Objects.requireNonNull(counts, "counts");
        Objects.requireNonNull(about, "about");
        parts = List.copyOf(parts);
        threads = List.copyOf(threads);
        people = List.copyOf(people);
        flags = List.copyOf(flags);
        points = List.copyOf(points);
        Objects.requireNonNull(order, "order");
        hints = List.copyOf(hints);
        Objects.requireNonNull(more, "more");
    }

    /**
     * What the story is about, in the author's words; every text may be empty.
     *
     * @param logline the story in a sentence or two
     * @param setting where and when it takes place
     * @param ending  the key of the ending the author aims for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record About(
            @ToolField("The story in a sentence or two, as the author wrote it; may be empty")
            @NotNull String logline,
            @ToolField("Where and when it takes place; may be empty") @NotNull String setting,
            @ToolField("Key of the ending the author aims for, such as well, badly or open; may be empty")
            @NotNull String ending) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public About {
            Objects.requireNonNull(logline, "logline");
            Objects.requireNonNull(setting, "setting");
            Objects.requireNonNull(ending, "ending");
        }
    }

    /**
     * How many entries of each list follow those in the answer.
     *
     * @param parts   how many parts
     * @param threads how many threads
     * @param people  how many people
     * @param flags   how many flags
     * @param points  how many ids of points
     * @param hints   how many hints
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record More(
            @ToolField("How many parts follow") int parts,
            @ToolField("How many threads follow") int threads,
            @ToolField("How many people follow") int people,
            @ToolField("How many flags follow") int flags,
            @ToolField("How many ids of points follow") int points,
            @ToolField("How many hints follow") int hints) {
    }

    /**
     * A part of the story's shape.
     *
     * @param id       the part's id
     * @param name     the part's name; its key in the catalog for a part of another version
     * @param question the question it asks; absent for a part of another version
     * @param progress {@code filled}, {@code later} or {@code open}
     * @param answer   the author's answer; may be empty
     * @param points   how many points stand in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Part(
            @ToolField("Id of the part; name it in part to list its points") @NotNull String id,
            @ToolField("Name of the part") @NotNull String name,
            @ToolField("The question the part asks the author") @NotNull Optional<String> question,
            @ToolField("filled, later (the author wants to be asked again) or open") @NotNull String progress,
            @ToolField("The author's answer; may be empty") @NotNull String answer,
            @ToolField("How many points stand in it") int points) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Part {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(question, "question");
            Objects.requireNonNull(progress, "progress");
            Objects.requireNonNull(answer, "answer");
        }
    }

    /**
     * A thread.
     *
     * @param id       the thread's id
     * @param name     its name; may be empty
     * @param question the question it keeps open; may be empty
     * @param points   how many points it has
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Strand(
            @ToolField("Id of the thread; name it in thread to list its points") @NotNull String id,
            @ToolField("Name of the thread; may be empty") @NotNull String name,
            @ToolField("The question the thread keeps open; may be empty") @NotNull String question,
            @ToolField("How many points it has") int points) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Strand {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(question, "question");
        }
    }

    /**
     * Somebody of the story.
     *
     * @param character the id of the character's document
     * @param name      the character's name; empty if it cannot be read
     * @param presence  {@code found}, {@code gone} or {@code unavailable}
     * @param points    how many points the character is in
     * @param arc       the character's arc; absent if there is none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Person(
            @ToolField("Id of the character's document") @NotNull String character,
            @ToolField("Name of the character; empty if it cannot be read") @NotNull String name,
            @ToolField("found, gone (there is no such character you may read) or unavailable (the Characters module "
                    + "does not answer you)")
            @NotNull String presence,
            @ToolField("How many points the character is in") int points,
            @ToolField("How the character changes; absent if there is no arc") @NotNull Optional<Arc> arc) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Person {
            Objects.requireNonNull(character, "character");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(presence, "presence");
            Objects.requireNonNull(arc, "arc");
        }
    }

    /**
     * How a character changes, in the author's words; every text may be empty.
     *
     * @param arc     the id of the arc's document
 * @param version the version of the arc, which arc_change needs to change it
     * @param role    the key of the character's role in the story
     * @param want    what the character wants
     * @param lack    what the character lacks
     * @param flaw    what gets in the character's own way
     * @param matters who matters to the character
     * @param voice   how the character speaks
     * @param change  what changes in the character
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Arc(
            @ToolField("Id of the arc's document") @NotNull String arc,
            @ToolField("Version of the arc; arc_change needs it to change the arc") @NotNull String version,
            @ToolField("Role in the story: lead, opposition, ally or other") @NotNull String role,
            @ToolField("What the character wants; may be empty") @NotNull String want,
            @ToolField("What the character lacks; may be empty") @NotNull String lack,
            @ToolField("What gets in the character's own way; may be empty") @NotNull String flaw,
            @ToolField("Who matters to the character; may be empty") @NotNull String matters,
            @ToolField("How the character speaks; may be empty") @NotNull String voice,
            @ToolField("What changes in the character; may be empty") @NotNull String change) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Arc {
            Objects.requireNonNull(arc, "arc");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(want, "want");
            Objects.requireNonNull(lack, "lack");
            Objects.requireNonNull(flaw, "flaw");
            Objects.requireNonNull(matters, "matters");
            Objects.requireNonNull(voice, "voice");
            Objects.requireNonNull(change, "change");
        }
    }

    /**
     * A flag the points set or need.
     *
     * @param key      the key the game reads; empty if the flag cannot be read
     * @param presence {@code found}, {@code gone} or {@code unavailable}
     * @param start    whether the game starts with the flag set
     * @param setBy    how many points set it
     * @param neededBy how many points need it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Flag(
            @ToolField("Key the game reads; empty if the flag cannot be read") @NotNull String key,
            @ToolField("found, gone (there is no such flag you may read) or unavailable (the World module does not "
                    + "answer you)")
            @NotNull String presence,
            @ToolField("Whether the game starts with the flag set") boolean start,
            @ToolField("How many points set it") int setBy,
            @ToolField("How many points need it") int neededBy) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Flag {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(presence, "presence");
        }
    }

    /**
     * Something the author may want to look at.
     *
     * @param code     what is pointed out
     * @param document the id of the document to look at
     * @param text     the sentence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Hint(
            @ToolField(value = "What is pointed out", example = "flag-not-set") @NotNull String code,
            @ToolField("Id of the document to look at") @NotNull String document,
            @ToolField("The hint as a sentence") @NotNull String text) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Hint {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(text, "text");
        }
    }
}
