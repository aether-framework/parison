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

package de.splatgames.parison.npc.api.speech;

import de.splatgames.aether.datafixers.api.codec.Codec;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A choice of the player: the answers there are.
 *
 * {@snippet lang=java id=choiceWithAnswers :
 * @NotNull
 * public static Choice invitation(@NotNull final FlagRef danced) {
 *     return Choice.builder().answers(List.of(
 *             Answer.builder("yes").effects(List.of(Effect.flag(danced, true))).build(),
 *             Answer.builder("no").build())).build();
 * }
 * }
 *
 * <p>A choice may have no answers yet, while somebody is still writing it. How many an engine can show is for the
 * module that exports the choice to say.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Answer
 */
public final class Choice {

    /**
     * The codec: {@code {"answers": [...]}}, with the answers as {@link Answer#CODEC} writes them.
     */
    @NotNull
    public static final Codec<Choice> CODEC = new SpeechJson.Form<>("choice", Choice::write, Choice::read);

    /**
     * The answers.
     */
    @NotNull
    @Unmodifiable
    private final List<Answer> answers;

    /**
     * The fields this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknown;

    /**
     * Creates a choice.
     *
     * @param builder what it holds
     */
    private Choice(@NotNull final Builder builder) {
        this.answers = builder.answers;
        this.unknown = builder.unknown;
    }

    /**
     * Starts a choice.
     *
     * @return a builder of a choice without answers
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder(Map.of());
    }

    /**
     * Starts a changed copy of this choice, which keeps the fields this version does not know.
     *
     * @return a builder that holds what this choice holds
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        return new Builder(this.unknown).answers(this.answers);
    }

    /**
     * Returns the answers.
     *
     * @return the answers, in the order they are shown; no two with the same id
     */
    @NotNull
    @Unmodifiable
    public List<Answer> answers() {
        return this.answers;
    }

    /**
     * Returns the names of the fields this version does not know and only keeps.
     *
     * @return the names, without those of the answers; empty for a choice this version understands entirely
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return Set.copyOf(this.unknown.keySet());
    }

    /**
     * Writes a choice.
     *
     * @param choice the choice
     * @return its JSON
     * @throws IllegalArgumentException if an answer cannot be stored
     */
    @NotNull
    private static JsonNode write(@NotNull final Choice choice) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.set("answers", SpeechJson.encode(Answer.CODEC, choice.answers));
        return SpeechJson.keep(node, choice.unknown);
    }

    /**
     * Reads a choice.
     *
     * @param node the JSON
     * @return the choice
     * @throws IllegalArgumentException if the JSON is no choice, or two answers have the same id
     */
    @NotNull
    private static Choice read(@NotNull final JsonNode node) {
        SpeechJson.object(node);
        return new Builder(SpeechJson.unknown(node, Set.of("answers")))
                .answers(SpeechJson.list(Answer.CODEC, node, "answers")).build();
    }

    /**
     * Compares by the answers and by the fields this version does not know.
     *
     * @param other the other object
     * @return {@code true} if both are the same choice
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Choice that && this.answers.equals(that.answers)
                && this.unknown.equals(that.unknown);
    }

    /**
     * Returns the hash code of the choice.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.answers, this.unknown);
    }

    /**
     * Returns the choice for messages.
     *
     * @return its answers
     */
    @NotNull
    @Override
    public String toString() {
        return "Choice" + this.answers;
    }

    /**
     * Collects what a choice holds. Not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The fields this version does not know.
         */
        @NotNull
        private final Map<String, JsonNode> unknown;

        /**
         * The answers.
         */
        @NotNull
        private List<Answer> answers = List.of();

        /**
         * Creates a builder.
         *
         * @param unknown the fields this version does not know, which nobody changes from here on
         */
        private Builder(@NotNull final Map<String, JsonNode> unknown) {
            this.unknown = unknown;
        }

        /**
         * Says which answers there are, in place of those said before.
         *
         * @param offered the answers, in the order they are shown
         * @return this builder
         * @throws NullPointerException     if {@code offered} is or holds {@code null}
         * @throws IllegalArgumentException if two answers have the same id
         */
        @NotNull
        public Builder answers(@NotNull final List<Answer> offered) {
            final List<Answer> copy = List.copyOf(offered);
            final Set<String> ids = new HashSet<>();
            for (final Answer answer : copy) {
                if (!ids.add(answer.id())) {
                    throw new IllegalArgumentException("Two answers have the id \"" + answer.id() + "\"");
                }
            }
            this.answers = copy;
            return this;
        }

        /**
         * Builds the choice.
         *
         * @return the choice
         */
        @NotNull
        @Contract("-> new")
        public Choice build() {
            return new Choice(this);
        }
    }
}
