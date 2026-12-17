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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What happens when in a scene, and what is true at each step, as the browser shows it.
 *
 * <p>A scene stops where it waits for the player, and nobody knows for how long. So it falls into stretches, and a
 * time is a number of milliseconds within one. What cannot be told is never a number: it says why, and which step is
 * the reason.
 *
 * <p>What is true at a step is written as the difference to a step before it, because most steps change one thing and
 * a scene may have thousands of them. Whoever goes through {@code order} once and applies every {@link Change} to
 * the whole moment it builds on gets all of them.
 *
 * @param of        what it was worked out from; equal exactly where the scene, the answers and the assumptions are
 * @param steps     every step of the scene by its id, also those on ways that are not taken
 * @param order     the ids of the steps from top to bottom
 * @param stretches the stretches between the waits for the player, those of the way that is played first
 * @param end       when the game goes on
 * @param rests     what {@code end} and {@code after} rest on, each kind of assumption once
 * @param start     what is true when the scene starts, as a whole
 * @param after     what is true when the game goes on
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Timeline(@NotNull @ToolField("What it was worked out from") String of,
                       @NotNull @ToolField("Every step by its id") Map<String, Step> steps,
                       @NotNull @ToolField("The steps from top to bottom") List<String> order,
                       @NotNull @ToolField("The stretches between waits for the player") List<Stretch> stretches,
                       @NotNull @ToolField("When the game goes on") Time end,
                       @NotNull @ToolField("What the end rests on") List<String> rests,
                       @NotNull @ToolField("What is true when the scene starts") Moment start,
                       @NotNull @ToolField("What is true when the game goes on") Change after) {

    /**
     * Copies the collections.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Timeline {
        steps = Collections.unmodifiableMap(new LinkedHashMap<>(steps));
        order = List.copyOf(order);
        stretches = List.copyOf(stretches);
        rests = List.copyOf(rests);
    }

    /**
     * When something happens, or why nobody can tell.
     *
     * @param known   whether it can be told
     * @param stretch the stretch it lies in, also where only the time within it cannot be told
     * @param millis  the milliseconds since the start of the stretch, only for a known time
     * @param why     the {@link Unknown#code()} of the reason, only for an unknown time
     * @param step    the step that is the reason, only for an unknown time
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Time(@ToolField("Whether it can be told") boolean known,
                       @NotNull @ToolField("The number of the stretch") Optional<Integer> stretch,
                       @NotNull @ToolField("Milliseconds since the stretch began") Optional<Long> millis,
                       @NotNull @ToolField("Why it cannot be told") Optional<String> why,
                       @NotNull @ToolField("The step that is the reason") Optional<String> step) {
    }

    /**
     * How long something takes, or why nobody can tell.
     *
     * @param known  whether it can be told
     * @param millis the milliseconds, only for a known length
     * @param why    the {@link Unknown#code()} of the reason, only for an unknown length
     * @param step   the step that is the reason, only for an unknown length
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Length(@ToolField("Whether it can be told") boolean known,
                         @NotNull @ToolField("The milliseconds") Optional<Long> millis,
                         @NotNull @ToolField("Why it cannot be told") Optional<String> why,
                         @NotNull @ToolField("The step that is the reason") Optional<String> step) {
    }

    /**
     * The part of a scene between two waits for the player.
     *
     * <p>Only what is played counts for its length, so a step that is not reached may lie behind its end.
     *
     * @param opened why a new one starts here; empty for the one the scene starts with
     * @param length how long it is played; unknown when it ends with a wait for the player, and the last one ends
     *               with the scene
     * @param taken  whether it lies on the way that is played
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stretch(@NotNull @ToolField("Why it starts") Optional<Length> opened,
                          @NotNull @ToolField("How long it is") Length length,
                          @ToolField("Whether it lies on the way that is played") boolean taken) {
    }

    /**
     * A step.
     *
     * @param from     when it starts
     * @param to       when it is over, with everything inside it
     * @param length   how long it takes by itself
     * @param reached  whether the scene plays it this way
     * @param waitsFor the steps that make it start later than the person wrote
     * @param ways     the ways through it, in their order
     * @param before   what is true when it starts
     * @param route    the way somebody walks, as points of the map; empty also where the routes of the whole answer
     *                 would have too many points
     * @param blocked  how far somebody gets whose way is blocked
     * @param assumes  everything that was assumed at this step: {@code plays} for its condition and {@code way} for
     *                 that of the way taken when nobody can tell them, {@code answer} for a choice without an answer,
     *                 {@code pace} for somebody who walks as fast as people usually do
     * @param rests    what was assumed before it, each kind once. Empty means that {@code reached}, {@code before}
     *                 and {@code from} are certain, and {@code pace} alone that only {@code from} is not
     * @param sound    a sound that starts here and goes on after the step
     * @param reading  the milliseconds people need to read what is said, as a guess
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Step(@NotNull @ToolField("When it starts") Time from,
                       @NotNull @ToolField("When it is over") Time to,
                       @NotNull @ToolField("How long it takes by itself") Length length,
                       @ToolField("Whether the scene plays it") boolean reached,
                       @NotNull @ToolField("The steps it waits for") List<String> waitsFor,
                       @NotNull @ToolField("The ways through it") List<Way> ways,
                       @NotNull @ToolField("What is true when it starts") Change before,
                       @NotNull @ToolField("The way somebody walks") Optional<List<Point>> route,
                       @NotNull @ToolField("How far somebody gets") Optional<Point> blocked,
                       @NotNull @ToolField("What was assumed at it") List<String> assumes,
                       @NotNull @ToolField("What was assumed before it") List<String> rests,
                       @NotNull @ToolField("A sound that goes on after it") Optional<StartedSound> sound,
                       @NotNull @ToolField("Milliseconds to read it") Optional<Long> reading) {

        /**
         * Copies the collections.
         *
         * @throws NullPointerException if a collection is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Step {
            waitsFor = List.copyOf(waitsFor);
            ways = List.copyOf(ways);
            route = route.map(List::copyOf);
            assumes = List.copyOf(assumes);
            rests = List.copyOf(rests);
        }
    }

    /**
     * A sound that a step starts and that is not over when the step is.
     *
     * @param channel where it is to be heard
     * @param file    the id of the sound
     * @param volume  how loud it is, from 0 to 1
     * @param loops   whether it goes on until something stops it; else it ends with the file, whose length only the
     *                file knows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record StartedSound(@NotNull @ToolField("The channel") String channel,
                               @NotNull @ToolField("The sound") String file,
                               @ToolField("How loud") double volume,
                               @ToolField("Whether it goes on until it is stopped") boolean loops) {
    }

    /**
     * A way through a step.
     *
     * @param outcome its id
     * @param taken   whether the scene goes it this way
     * @param steps   the ids of the steps directly in it
     * @param from    when the first of them may start
     * @param to      when it is over
     * @param rests   what its end rests on, with everything inside, each kind of assumption once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Way(@NotNull @ToolField("The way") String outcome,
                      @ToolField("Whether the scene goes it") boolean taken,
                      @NotNull @ToolField("The steps in it") List<String> steps,
                      @NotNull @ToolField("When it starts") Time from,
                      @NotNull @ToolField("When it is over") Time to,
                      @NotNull @ToolField("What its end rests on") List<String> rests) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Way {
            steps = List.copyOf(steps);
            rests = List.copyOf(rests);
        }
    }

    /**
     * A point of a map.
     *
     * @param x the pixels from the left
     * @param y the pixels from the top
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Point(@ToolField("Pixels from the left") double x, @ToolField("Pixels from the top") double y) {
    }

    /**
     * What is true at a moment.
     *
     * @param map    the map the scene shows; empty without one the person may see
     * @param people the cast, by the names the scene gives them
     * @param facts  what the scene asks or changes of the world, as far as it is known: {@code flag:<id>} as 1 or 0,
     *               {@code variable:<id>}, {@code input:<id>} and {@code fact:<kind> <subject>}
     * @param camera what the camera shows
     * @param sounds what goes on to be heard until something stops it, by channel
     * @param variant which variant of the maps is to be seen, by dimension
     * @param unsure  what nobody can tell any more, so that only the last thing known is said: {@code map},
     *                {@code camera}, {@code sounds} where others may be heard too, and {@code variant}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Moment(@NotNull @ToolField("The map") Optional<String> map,
                         @NotNull @ToolField("The cast by their ids in the scene") Map<String, Person> people,
                         @NotNull @ToolField("What is known of the world") Map<String, VariableValue> facts,
                         @NotNull @ToolField("What the camera shows") Camera camera,
                         @NotNull @ToolField("What is to be heard, by channel") Map<String, Sound> sounds,
                         @NotNull @ToolField("The variant of the maps") Map<String, String> variant,
                         @NotNull @ToolField("What nobody can tell any more") List<String> unsure) {

        /**
         * Copies the maps.
         *
         * @throws NullPointerException if a map is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Moment {
            people = Collections.unmodifiableMap(new LinkedHashMap<>(people));
            facts = Collections.unmodifiableMap(new LinkedHashMap<>(facts));
            sounds = Collections.unmodifiableMap(new LinkedHashMap<>(sounds));
            variant = Collections.unmodifiableMap(new LinkedHashMap<>(variant));
            unsure = List.copyOf(unsure);
        }
    }

    /**
     * What is true at a moment, as the difference to another one.
     *
     * <p>First everything in {@code gone} is taken away, then the rest is put in: the entries of the maps one by one,
     * everything else as a whole.
     *
     * @param since   the step whose moment it builds on, always one earlier in the order; empty for the start
     * @param map     the map the scene shows now
     * @param people  those who are somewhere else or look different
     * @param facts   what is something else in the world
     * @param camera  what the camera shows now
     * @param sounds  what is to be heard now and was not, or not that way
     * @param variant the dimensions that have another value
     * @param unsure  what nobody can tell any more, as a whole list
     * @param gone    what is not there any more: {@code map}, all {@code facts}, or one entry such as
     *                {@code sounds:music}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Change(@NotNull @ToolField("The step it builds on") Optional<String> since,
                         @NotNull @ToolField("The map") Optional<String> map,
                         @NotNull @ToolField("People who changed") Optional<Map<String, Person>> people,
                         @NotNull @ToolField("Facts that changed") Optional<Map<String, VariableValue>> facts,
                         @NotNull @ToolField("What the camera shows") Optional<Camera> camera,
                         @NotNull @ToolField("Sounds that changed") Optional<Map<String, Sound>> sounds,
                         @NotNull @ToolField("Dimensions that changed") Optional<Map<String, String>> variant,
                         @NotNull @ToolField("What nobody can tell any more") Optional<List<String>> unsure,
                         @NotNull @ToolField("What is not there any more") Optional<List<String>> gone) {

        /**
         * Copies the collections.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Change {
            people = people.map(changed -> Collections.unmodifiableMap(new LinkedHashMap<>(changed)));
            facts = facts.map(changed -> Collections.unmodifiableMap(new LinkedHashMap<>(changed)));
            sounds = sounds.map(changed -> Collections.unmodifiableMap(new LinkedHashMap<>(changed)));
            variant = variant.map(changed -> Collections.unmodifiableMap(new LinkedHashMap<>(changed)));
            unsure = unsure.map(List::copyOf);
            gone = gone.map(List::copyOf);
        }
    }

    /**
     * Where somebody is.
     *
     * @param where  "here", "away" when they are not to be seen, "anywhere" when the game has them
     *               somewhere, or {@code unknown}
     * @param map    the map they are on; empty without one the person may see
     * @param at     the point they stand at; empty unless {@code where} is "here"
     * @param facing where they look, such as {@code south}
     * @param look   the look they have, from a memory or the cast; empty for the one they usually have
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Person(@NotNull @ToolField("here, away, anywhere or unknown") String where,
                         @NotNull @ToolField("The map they are on") Optional<String> map,
                         @NotNull @ToolField("The point they stand at") Optional<Point> at,
                         @NotNull @ToolField("Where they look") Optional<String> facing,
                         @NotNull @ToolField("The look they have") Optional<String> look) {
    }

    /**
     * What the camera shows.
     *
     * @param at   the middle of the picture; empty while it stays with the player, or when nobody knows
     * @param zoom how close it is, 1 for the usual size
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Camera(@NotNull @ToolField("The middle of the picture") Optional<Point> at,
                         @ToolField("How close it is") double zoom) {
    }

    /**
     * A sound that goes on.
     *
     * @param file   the id of the sound
     * @param volume how loud it is, from 0 to 1
     * @param known  whether it is certain; else it is only the last thing known
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sound(@NotNull @ToolField("The sound") String file, @ToolField("How loud") double volume,
                        @ToolField("Whether it is certain") boolean known) {
    }
}
