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
package de.splatgames.parison.translation.api.owned;

import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.SpeakerRef;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * One text a document has, such as a line of a scene: its name in the document and what a translator should know about
 * it.
 *
 * <p>The text itself is not here. It is in Translation, in the row of the slot, where it is written through
 * {@link OwnedText#ACTION}; a slot nobody has written yet has no row and reads as empty.
 * {@snippet lang=java :
 * OwnedSlot.of("step." + step.id() + ".text")
 *         .speaker(step.speaker())
 *         .context("Mira, when the player comes back without the key")
 *         .maxLength(120);
 * }
 *
 * <p>The name must not change while the text is the same one: make it from the stable id of the element that has the
 * text, never from its position. What Translation shows beside the text (speaker, context, limit) is taken from the
 * document whenever the document is stored, so it is never out of date and nobody has to copy it.
 *
 * <p>Instances are immutable and thread-safe; every method returns a new slot.
 *
 * @param name        the slot, valid by {@link OwnerRef#isValidSlot(String)}
 * @param speaker     the document that says the text, such as a character
 * @param context     what a translator should know, written by the module, apart from the note people write
 * @param maxLength   the most characters the text and its translations may have
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentTexts
 */
public record OwnedSlot(@NotNull String name,
                        @NotNull Optional<SpeakerRef> speaker,
                        @NotNull Optional<String> context,
                        @NotNull OptionalInt maxLength) implements DocumentTexts.Item {

    /**
     * The most characters of a context, in code points. A longer one is cut, since it may quote what a person wrote.
     */
    public static final int MAX_CONTEXT_LENGTH = 1_000;

    /**
     * The largest limit of a text's length.
     */
    public static final int MAX_LENGTH_LIMIT = 10_000;

    /**
     * Checks the components and fits the context: one that is too long is cut, and a blank one counts as none.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a valid slot or {@code maxLength} is not between 1 and
     *                                  {@value #MAX_LENGTH_LIMIT}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OwnedSlot {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(speaker, "speaker");
        Objects.requireNonNull(maxLength, "maxLength");
        if (!OwnerRef.isValidSlot(name)) {
            throw new IllegalArgumentException("Invalid slot \"" + name + "\"");
        }
        if (maxLength.isPresent() && (maxLength.getAsInt() < 1 || maxLength.getAsInt() > MAX_LENGTH_LIMIT)) {
            throw new IllegalArgumentException("The limit of the slot " + name + " is " + maxLength.getAsInt()
                    + "; use a whole number from 1 to " + MAX_LENGTH_LIMIT);
        }
        context = Objects.requireNonNull(context, "context").map(given -> cut(given.strip()))
                .filter(given -> !given.isBlank());
    }

    /**
     * Returns a slot with nothing but its name.
     *
     * @param name the slot
     * @return the slot
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a valid slot
     */
    @NotNull
    @Contract("_ -> new")
    public static OwnedSlot of(@NotNull final String name) {
        return new OwnedSlot(name, Optional.empty(), Optional.empty(), OptionalInt.empty());
    }

    /**
     * Returns the slot said by a document, such as a character.
     *
     * @param document the document that says the text
     * @return the slot
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public OwnedSlot speaker(@NotNull final DocumentRef document) {
        return new OwnedSlot(this.name, Optional.of(new SpeakerRef(document)), this.context, this.maxLength);
    }

    /**
     * Returns the slot with what a translator should know about the text.
     *
     * @param known the context, in the language the texts are written in; blank for none, and cut if it is too long
     * @return the slot
     * @throws NullPointerException if {@code known} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public OwnedSlot context(@NotNull final String known) {
        return new OwnedSlot(this.name, this.speaker, Optional.of(known), this.maxLength);
    }

    /**
     * Returns the slot with a limit of the text's length.
     *
     * @param characters the most characters of the text and its translations, in code points
     * @return the slot
     * @throws IllegalArgumentException if {@code characters} is not between 1 and {@value #MAX_LENGTH_LIMIT}
     */
    @NotNull
    @Contract("_ -> new")
    public OwnedSlot maxLength(final int characters) {
        return new OwnedSlot(this.name, this.speaker, this.context, OptionalInt.of(characters));
    }

    /**
     * Cuts a context that is too long.
     *
     * @param text the context
     * @return the text, ending in an ellipsis if it was cut
     */
    @NotNull
    private static String cut(@NotNull final String text) {
        return text.codePointCount(0, text.length()) <= MAX_CONTEXT_LENGTH ? text
                : text.substring(0, text.offsetByCodePoints(0, MAX_CONTEXT_LENGTH - 1)) + "…";
    }
}
