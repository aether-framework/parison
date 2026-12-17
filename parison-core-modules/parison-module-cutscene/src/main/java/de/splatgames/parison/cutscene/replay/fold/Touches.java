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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.Subject;
import de.splatgames.parison.world.api.condition.Terms;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What a step reads when it starts, and what it changes until it ends.
 *
 * <p>These decide who waits for whom: a step waits until an earlier one has ended if it reads or changes something
 * that one changes, and until an earlier one has started if it changes something that one reads.
 *
 * @param reads      the things it reads
 * @param changes    the things it changes
 * @param readsAll   whether it may read anything
 * @param changesAll whether it may change anything
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Touches(@NotNull Set<Thing> reads, @NotNull Set<Thing> changes, boolean readsAll, boolean changesAll) {

    /**
     * A step that touches nothing, so that nobody waits for it.
     */
    @NotNull
    public static final Touches NOTHING = new Touches(Set.of(), Set.of(), false, false);

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Touches {
        reads = Collections.unmodifiableSet(Objects.requireNonNull(reads, "reads"));
        changes = Collections.unmodifiableSet(Objects.requireNonNull(changes, "changes"));
    }

    /**
     * Returns what a condition reads.
     *
     * @param scene     the scene, for its cast
     * @param condition the condition
     * @return what it reads
     */
    @NotNull
    public static Touches of(@NotNull final Scene scene, @NotNull final Condition condition) {
        return new Draft(scene).reads(condition).done();
    }

    /**
     * Collects what a step touches.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Draft {

        /**
         * The scene, for its cast.
         */
        @NotNull
        private final Scene scene;

        /**
         * The things read so far.
         */
        @NotNull
        private final Set<Thing> reads = new HashSet<>();

        /**
         * The things changed so far.
         */
        @NotNull
        private final Set<Thing> changes = new HashSet<>();

        /**
         * Whether anything may be read.
         */
        private boolean readsAll;

        /**
         * Whether anything may be changed.
         */
        private boolean changesAll;

        /**
         * Creates a step that touches nothing yet.
         *
         * @param scene the scene
         */
        Draft(@NotNull final Scene scene) {
            this.scene = scene;
        }

        /**
         * Adds what a condition reads.
         *
         * @param condition the condition
         * @return this draft
         */
        @NotNull
        Draft reads(@NotNull final Condition condition) {
            switch (condition) {
                case Condition.All(var conditions) -> conditions.forEach(this::reads);
                case Condition.Any(var conditions) -> conditions.forEach(this::reads);
                case Condition.Not(var denied) -> reads(denied);
                case Condition.Term term -> reads(term);
            }
            return this;
        }

        /**
         * Adds what one term reads. A term of another module may read anything.
         *
         * @param term the term
         */
        private void reads(@NotNull final Condition.Term term) {
            switch (term.term()) {
                case Terms.FLAG -> param(term, Terms.FLAG_PARAM, FlagRef.CODEC)
                        .ifPresent(flag -> this.reads.add(new Thing(Thing.Kind.FLAG, flag.flag())));
                case Terms.VARIABLE -> param(term, Terms.VARIABLE_PARAM, VariableRef.CODEC)
                        .ifPresent(variable -> this.reads.add(new Thing(Thing.Kind.VARIABLE, variable.variable())));
                case Terms.TIME, Terms.WEEKDAY, Terms.PERIOD, Terms.PERIOD_DAY -> this.reads.add(Thing.TIME);
                case Terms.AT -> member(term.subject()).ifPresent(who -> this.reads.add(Thing.person(who)));
                default -> readsAll();
            }
        }

        /**
         * Reads a parameter of a term.
         *
         * @param term  the term
         * @param name  the parameter
         * @param codec how it is stored
         * @param <A>   what it holds
         * @return its value, or empty when it is missing or cannot be read
         */
        @NotNull
        private static <A> Optional<A> param(@NotNull final Condition.Term term, @NotNull final String name,
                                             @NotNull final Codec<A> codec) {
            final JsonNode stored = term.params().get(name);
            return stored == null ? Optional.empty() : codec.parse(JsonNodeOps.INSTANCE, stored).result();
        }

        /**
         * Returns who of the cast a condition is about.
         *
         * @param subject the subject of a term
         * @return the id in the cast, or empty when it is nobody of the cast
         */
        @NotNull
        private Optional<String> member(@NotNull final Subject subject) {
            return this.scene.cast().stream().filter(member -> member.participant().filter(who -> switch (subject) {
                case Subject.Player ignored -> who.isPlayer();
                case Subject.Named(var character) -> who.character()
                        .filter(reference -> reference.character().equals(character)).isPresent();
                case Subject.This ignored -> false;
                case Subject.Here ignored -> false;
            }).isPresent()).findFirst().map(member -> member.id());
        }

        /**
         * Adds who a place is near to.
         *
         * @param spot the place, or {@code null}
         * @return this draft
         */
        @NotNull
        Draft reads(@Nullable final Spot spot) {
            if (spot != null) {
                spot.as(Spot.NEAR).ifPresent(near -> this.reads.add(Thing.person(near.who())));
            }
            return this;
        }

        /**
         * Adds a thing that is read.
         *
         * @param thing the thing
         * @return this draft
         */
        @NotNull
        Draft reads(@NotNull final Thing thing) {
            this.reads.add(thing);
            return this;
        }

        /**
         * Adds a thing that is changed.
         *
         * @param thing the thing
         * @return this draft
         */
        @NotNull
        Draft changes(@NotNull final Thing thing) {
            this.changes.add(thing);
            return this;
        }

        /**
         * Notes that anything may be read.
         *
         * @return this draft
         */
        @NotNull
        Draft readsAll() {
            this.readsAll = true;
            return this;
        }

        /**
         * Notes that anything may be changed.
         *
         * @return this draft
         */
        @NotNull
        Draft changesAll() {
            this.changesAll = true;
            return this;
        }

        /**
         * Returns what was collected.
         *
         * @return what the step touches
         */
        @NotNull
        Touches done() {
            return this.reads.isEmpty() && this.changes.isEmpty() && !this.readsAll && !this.changesAll ? NOTHING
                    : new Touches(this.reads, this.changes, this.readsAll, this.changesAll);
        }
    }
}
