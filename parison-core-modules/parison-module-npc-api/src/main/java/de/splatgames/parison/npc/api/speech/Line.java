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
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.reference.ExpressionRef;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * One spoken line: who says it, with which expression and in which recording. A line nobody says is narration.
 *
 * <p>What is said is not part of it: the module that stores the line names a {@link TextSlot} for it.
 *
 * {@snippet lang=java id=spokenLine :
 * @NotNull
 * public static Line recorded(@NotNull final Participant speaker, @NotNull final AssetRef voice) {
 *     return Line.builder().speaker(speaker.id()).voice(voice).build();
 * }
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Line {

    /**
     * The codec: {@code {"speaker": "mira", "expression": {"cast": ..., "expression": ...}, "voice": {"asset": ...}}},
     * where each field may be missing. The expression and the recording count as references of the document that holds
     * the line.
     */
    @NotNull
    public static final Codec<Line> CODEC = new SpeechJson.Form<>("line", Line::write, Line::read);

    /**
     * The id of the participant who speaks, or {@code null} for narration.
     */
    @Nullable
    private final String speaker;

    /**
     * The expression, or {@code null} for the speaker's usual one.
     */
    @Nullable
    private final ExpressionRef expression;

    /**
     * The recording, or {@code null} for none.
     */
    @Nullable
    private final AssetRef voice;

    /**
     * The fields this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknown;

    /**
     * Creates a line.
     *
     * @param builder what it holds
     */
    private Line(@NotNull final Builder builder) {
        this.speaker = builder.speaker;
        this.expression = builder.expression;
        this.voice = builder.voice;
        this.unknown = builder.unknown;
    }

    /**
     * Starts a line.
     *
     * @return a builder of a narration without a recording
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder(Map.of());
    }

    /**
     * Starts a changed copy of this line, which keeps the fields this version does not know.
     *
     * @return a builder that holds what this line holds
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        return new Builder(this.unknown).speaker(this.speaker).expression(this.expression).voice(this.voice);
    }

    /**
     * Returns who speaks.
     *
     * @return the {@linkplain Participant#id() id of the participant}, or empty for narration
     */
    @NotNull
    public Optional<String> speaker() {
        return Optional.ofNullable(this.speaker);
    }

    /**
     * Returns the expression the speaker shows.
     *
     * @return the expression, or empty for the speaker's usual one
     */
    @NotNull
    public Optional<ExpressionRef> expression() {
        return Optional.ofNullable(this.expression);
    }

    /**
     * Returns the recording of the line.
     *
     * @return the sound file, or empty if there is none
     */
    @NotNull
    public Optional<AssetRef> voice() {
        return Optional.ofNullable(this.voice);
    }

    /**
     * Returns the names of the fields this version does not know and only keeps.
     *
     * @return the names; empty for a line this version understands entirely
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return Set.copyOf(this.unknown.keySet());
    }

    /**
     * Writes a line.
     *
     * @param line the line
     * @return its JSON
     */
    @NotNull
    private static JsonNode write(@NotNull final Line line) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        if (line.speaker != null) {
            node.put("speaker", line.speaker);
        }
        if (line.expression != null) {
            node.set("expression", SpeechJson.encode(ExpressionRef.CODEC, line.expression));
        }
        if (line.voice != null) {
            node.set("voice", SpeechJson.encode(AssetRef.CODEC, line.voice));
        }
        return SpeechJson.keep(node, line.unknown);
    }

    /**
     * Reads a line.
     *
     * @param node the JSON
     * @return the line
     * @throws IllegalArgumentException if the JSON is no line
     */
    @NotNull
    private static Line read(@NotNull final JsonNode node) {
        SpeechJson.object(node);
        return new Builder(SpeechJson.unknown(node, Set.of("speaker", "expression", "voice")))
                .speaker(SpeechJson.text(node, "speaker"))
                .expression(SpeechJson.value(ExpressionRef.CODEC, node, "expression"))
                .voice(SpeechJson.value(AssetRef.CODEC, node, "voice")).build();
    }

    /**
     * Compares by everything the line holds, the fields this version does not know included.
     *
     * @param other the other object
     * @return {@code true} if both are the same line
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Line that && Objects.equals(this.speaker, that.speaker)
                && Objects.equals(this.expression, that.expression) && Objects.equals(this.voice, that.voice)
                && this.unknown.equals(that.unknown);
    }

    /**
     * Returns the hash code of the line.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.speaker, this.expression, this.voice, this.unknown);
    }

    /**
     * Returns the line for messages.
     *
     * @return its JSON
     */
    @NotNull
    @Override
    public String toString() {
        return write(this).toString();
    }

    /**
     * Collects what a line holds. Not thread-safe.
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
         * The id of the participant who speaks, or {@code null} for narration.
         */
        @Nullable
        private String speaker;

        /**
         * The expression, or {@code null} for the speaker's usual one.
         */
        @Nullable
        private ExpressionRef expression;

        /**
         * The recording, or {@code null} for none.
         */
        @Nullable
        private AssetRef voice;

        /**
         * Creates a builder.
         *
         * @param unknown the fields this version does not know, which nobody changes from here on
         */
        private Builder(@NotNull final Map<String, JsonNode> unknown) {
            this.unknown = unknown;
        }

        /**
         * Says who speaks.
         *
         * @param participant the {@linkplain Participant#id() id of the participant}, or {@code null} for narration
         * @return this builder
         * @throws IllegalArgumentException if it is no id of a participant
         */
        @NotNull
        public Builder speaker(@Nullable final String participant) {
            this.speaker = participant == null ? null : PartId.require(participant, "the participant who speaks");
            return this;
        }

        /**
         * Says which expression the speaker shows.
         *
         * @param shown the expression, or {@code null} for the speaker's usual one
         * @return this builder
         */
        @NotNull
        public Builder expression(@Nullable final ExpressionRef shown) {
            this.expression = shown;
            return this;
        }

        /**
         * Says which recording is played.
         *
         * @param recording the sound file, or {@code null} for none
         * @return this builder
         */
        @NotNull
        public Builder voice(@Nullable final AssetRef recording) {
            this.voice = recording;
            return this;
        }

        /**
         * Builds the line.
         *
         * @return the line
         */
        @NotNull
        @Contract("-> new")
        public Line build() {
            return new Line(this);
        }
    }
}
