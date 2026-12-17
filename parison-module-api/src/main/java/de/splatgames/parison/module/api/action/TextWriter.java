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
package de.splatgames.parison.module.api.action;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * How an action writes the texts of one document type for the generic text tool, as
 * {@link ActionSpec#writesTexts(DocumentType, TextSlots, Function)} declared it: which slots a document has, and how
 * one text becomes the action's input.
 *
 * <p>{@link ActionDefinition#texts()} lists one per type. The host reads the document, asks {@link #has} for every
 * slot an agent names and refuses the whole call if one is unknown; only then does it run the action with
 * {@link #input}'s result.
 *
 * <p>Instances are immutable and thread-safe as far as the functions are.
 *
 * @param <I>   the action's input
 * @param type  the document type whose texts the action writes
 * @param slots tells which slots a document of the type has; it receives content of {@code type}'s value type
 * @param input turns one text into the action's input; it must not return {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TextWriter<I>(@NotNull DocumentType<?> type,
                            @NotNull TextSlots<Object> slots,
                            @NotNull Function<? super DocumentText, ? extends I> input) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TextWriter {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(slots, "slots");
        Objects.requireNonNull(input, "input");
    }

    /**
     * Returns how an action writes the texts of a type, with the slot check typed to the type's content.
     *
     * @param <T>   the content type
     * @param <I>   the action's input
     * @param type  the document type
     * @param slots tells which slots a document of the type has
     * @param input turns one text into the action's input
     * @return the writer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T, I> TextWriter<I> of(@NotNull final DocumentType<T> type,
                                          @NotNull final TextSlots<? super T> slots,
                                          @NotNull final Function<? super DocumentText, ? extends I> input) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(slots, "slots");
        return new TextWriter<>(type, (content, extensions, slot) -> slots.has(type.valueType().cast(content),
                extensions, slot), input);
    }

    /**
     * Tells whether a document of the type has a text slot.
     *
     * @param content    the document's content, of the type's value type
     * @param extensions what the modules the project uses contribute
     * @param slot       the slot
     * @return whether the document has the slot, as the module answers
     * @throws NullPointerException if an argument is {@code null}
     * @throws ClassCastException   if {@code content} is not of the type's value type
     */
    public boolean has(@NotNull final Object content, @NotNull final Extensions extensions,
                       @NotNull final String slot) {
        return this.slots.has(Objects.requireNonNull(content, "content"),
                Objects.requireNonNull(extensions, "extensions"), Objects.requireNonNull(slot, "slot"));
    }

    /**
     * Turns one text into the action's input.
     *
     * @param text the text
     * @return the action's input
     * @throws NullPointerException if {@code text} is {@code null} or the function returns {@code null}
     */
    @NotNull
    public I inputFor(@NotNull final DocumentText text) {
        return Objects.requireNonNull(this.input.apply(Objects.requireNonNull(text, "text")), "input");
    }
}
