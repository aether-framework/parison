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
package de.splatgames.parison.dialog.api.document;

import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * One answer the player can give in a conversation, with the choice it belongs to and the place of its text.
 *
 * <p>The id of an answer is unique only in its choice, so whoever remembers an answer keeps {@link #choice()} and the
 * {@linkplain Answer#id() id} of {@link #answer()}. Both stay the same when people change the text, the order or the
 * place of the answer.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogAnswer {

    /**
     * The id of the node that offers it.
     */
    @NotNull
    private final String choice;

    /**
     * The answer.
     */
    @NotNull
    private final Answer answer;

    /**
     * The place of its text.
     */
    @NotNull
    private final TextSlot text;

    /**
     * Creates an answer.
     *
     * @param choice the id of the node that offers it
     * @param answer the answer
     * @param text   the place of its text
     */
    private DialogAnswer(@NotNull final String choice, @NotNull final Answer answer, @NotNull final TextSlot text) {
        this.choice = Objects.requireNonNull(choice, "choice");
        this.answer = Objects.requireNonNull(answer, "answer");
        this.text = Objects.requireNonNull(text, "text");
    }

    /**
     * Creates an answer; the Dialogs module does it, and the test of a module that reads answers may.
     *
     * @param choice the id of the node that offers it
     * @param answer the answer
     * @param text   the place of its text
     * @return the answer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static DialogAnswer of(@NotNull final String choice, @NotNull final Answer answer,
                                  @NotNull final TextSlot text) {
        return new DialogAnswer(choice, answer, text);
    }

    /**
     * Returns the choice the answer belongs to.
     *
     * @return the id of the node that offers it, unique in the conversation
     */
    @NotNull
    public String choice() {
        return this.choice;
    }

    /**
     * Returns the answer.
     *
     * @return its id, when it is offered and what it changes
     */
    @NotNull
    public Answer answer() {
        return this.answer;
    }

    /**
     * Returns the place of the text.
     *
     * @return the slot whose name finds the text in Translation, under the document of the conversation
     */
    @NotNull
    public TextSlot text() {
        return this.text;
    }

    /**
     * Returns the choice and the answer, for messages and logs.
     *
     * @return {@code DialogAnswer[<choice>.<answer>]}
     */
    @NotNull
    @Override
    public String toString() {
        return "DialogAnswer[" + this.choice + "." + this.answer.id() + "]";
    }
}
