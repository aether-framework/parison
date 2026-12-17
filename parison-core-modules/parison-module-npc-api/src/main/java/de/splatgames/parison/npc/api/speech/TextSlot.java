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

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One text a line, a choice or another part of a scene needs: its name, and what a translator has to know about it.
 *
 * <p>A slot says that there is a text, not what it says. The module that stores the part derives its slots from it, the
 * same ones every time, and the texts are found by them:
 *
 * {@snippet lang=java id=textsOfAChoice :
 * @NotNull
 * public static List<TextSlot> textsOf(@NotNull final Choice choice, @NotNull final Participant player) {
 *     return choice.answers().stream().map(answer -> TextSlot.builder("answer." + answer.id())
 *             .speaker(player.id()).maxLength(60).context("An answer of the player").build()).toList();
 * }
 * }
 *
 * <p>A slot is never stored, so it has no codec. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TextSlot {

    /**
     * The longest name. The module that stores the part puts its own place in front of it.
     */
    public static final int MAX_NAME_LENGTH = 80;

    /**
     * The largest limit a text can have.
     */
    public static final int MAX_TEXT_LENGTH = 10_000;

    /**
     * The form of a name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]*(\\.[a-z0-9][a-z0-9_-]*)*");

    /**
     * The name.
     */
    @NotNull
    private final String name;

    /**
     * The id of the participant who says the text, or {@code null} if nobody does.
     */
    @Nullable
    private final String speaker;

    /**
     * The limit in characters, or {@code null} for none.
     */
    @Nullable
    private final Integer maxLength;

    /**
     * What a translator has to know, or {@code null} for nothing.
     */
    @Nullable
    private final String context;

    /**
     * Creates a slot.
     *
     * @param builder what it holds
     */
    private TextSlot(@NotNull final Builder builder) {
        this.name = builder.name;
        this.speaker = builder.speaker;
        this.maxLength = builder.maxLength;
        this.context = builder.context;
    }

    /**
     * Starts a slot.
     *
     * @param name the name, unique in the part that needs the text, such as {@code text} or {@code answer.yes}:
     *             segments of lower-case letters, digits, underscores and hyphens separated by dots, each starting with
     *             a letter or a digit, at most {@value #MAX_NAME_LENGTH} characters
     * @return a builder of a slot nobody says, without a limit and without a context
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name has another form
     */
    @NotNull
    @Contract("_ -> new")
    public static Builder builder(@NotNull final String name) {
        return new Builder(name);
    }

    /**
     * Returns the name.
     *
     * @return the name, unique in the part that needs the text
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns who says the text.
     *
     * @return the {@linkplain Participant#id() id of the participant}, or empty if nobody says it
     */
    @NotNull
    public Optional<String> speaker() {
        return Optional.ofNullable(this.speaker);
    }

    /**
     * Returns how long the text may be, in every language.
     *
     * @return the limit in characters, from 1 to {@value #MAX_TEXT_LENGTH}, or empty for none
     */
    @NotNull
    public OptionalInt maxLength() {
        return this.maxLength == null ? OptionalInt.empty() : OptionalInt.of(this.maxLength);
    }

    /**
     * Returns what a translator has to know about the text, beside who says it.
     *
     * @return the context, or empty for none
     */
    @NotNull
    public Optional<String> context() {
        return Optional.ofNullable(this.context);
    }

    /**
     * Compares by everything the slot holds.
     *
     * @param other the other object
     * @return {@code true} if both are the same slot
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final TextSlot that && this.name.equals(that.name)
                && Objects.equals(this.speaker, that.speaker) && Objects.equals(this.maxLength, that.maxLength)
                && Objects.equals(this.context, that.context);
    }

    /**
     * Returns the hash code of the slot.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.speaker, this.maxLength, this.context);
    }

    /**
     * Returns the slot for messages.
     *
     * @return its name and what it holds
     */
    @NotNull
    @Override
    public String toString() {
        return "TextSlot[" + this.name + ", speaker " + this.speaker + ", at most " + this.maxLength + ", "
                + this.context + "]";
    }

    /**
     * Collects what a slot holds. Not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * The id of the participant who says the text, or {@code null} if nobody does.
         */
        @Nullable
        private String speaker;

        /**
         * The limit in characters, or {@code null} for none.
         */
        @Nullable
        private Integer maxLength;

        /**
         * What a translator has to know, or {@code null} for nothing.
         */
        @Nullable
        private String context;

        /**
         * Creates a builder.
         *
         * @param name the name
         * @throws NullPointerException     if {@code name} is {@code null}
         * @throws IllegalArgumentException if the name has another form
         */
        private Builder(@NotNull final String name) {
            if (Objects.requireNonNull(name, "name").length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("The name of a text is made of dot-separated lower-case segments "
                        + "and has at most " + MAX_NAME_LENGTH + " characters, unlike \"" + name + "\"");
            }
            this.name = name;
        }

        /**
         * Says who says the text.
         *
         * @param participant the {@linkplain Participant#id() id of the participant}, or {@code null} if nobody says it
         * @return this builder
         * @throws IllegalArgumentException if it is no id of a participant
         */
        @NotNull
        public Builder speaker(@Nullable final String participant) {
            this.speaker = participant == null ? null : PartId.require(participant, "the participant who speaks");
            return this;
        }

        /**
         * Limits the text in every language.
         *
         * @param characters the most characters the text may have, from 1 to {@value #MAX_TEXT_LENGTH}
         * @return this builder
         * @throws IllegalArgumentException if the limit is out of range
         */
        @NotNull
        public Builder maxLength(final int characters) {
            if (characters < 1 || characters > MAX_TEXT_LENGTH) {
                throw new IllegalArgumentException("A text is limited to 1 to " + MAX_TEXT_LENGTH
                        + " characters, not " + characters);
            }
            this.maxLength = characters;
            return this;
        }

        /**
         * Tells translators about the text.
         *
         * @param note what they have to know beside who says it, such as "An answer of the player"
         * @return this builder
         * @throws NullPointerException     if {@code note} is {@code null}
         * @throws IllegalArgumentException if it is blank
         */
        @NotNull
        public Builder context(@NotNull final String note) {
            if (note.isBlank()) {
                throw new IllegalArgumentException("A context says something");
            }
            this.context = note;
            return this;
        }

        /**
         * Builds the slot.
         *
         * @return the slot
         */
        @NotNull
        @Contract("-> new")
        public TextSlot build() {
            return new TextSlot(this);
        }
    }
}
