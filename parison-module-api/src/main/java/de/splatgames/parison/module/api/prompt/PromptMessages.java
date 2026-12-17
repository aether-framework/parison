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
package de.splatgames.parison.module.api.prompt;

import de.splatgames.parison.module.api.resource.ResourceUri;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The messages a rendered prompt hands the client: texts and attached resources, in order.
 *
 * <p>Each method returns a new instance with one more message:
 * {@snippet lang=java id=renderPromptMessages :
 * final PromptMessages messages = PromptMessages.user("Review the terms of the glossary below for consistency.")
 *         .resource(ResourceUri.document(call.project(), call.input().glossary()));
 * }
 * An attached resource is read by the client through Parison with the same rights as the agent's own reads, so a
 * prompt never hands over what the caller may not read.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptProvider
 */
public final class PromptMessages {

    /**
     * The messages in order.
     */
    @NotNull
    @Unmodifiable
    private final List<PromptMessage> messages;

    /**
     * Creates the messages.
     *
     * @param messages the messages in order, already copied
     */
    private PromptMessages(@NotNull @Unmodifiable final List<PromptMessage> messages) {
        this.messages = messages;
    }

    /**
     * Returns messages that start with a text of the person.
     *
     * @param text the text, not blank
     * @return the messages
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static PromptMessages user(@NotNull final String text) {
        return new PromptMessages(List.of()).plus(new PromptMessage(PromptMessage.Role.USER, text, null));
    }

    /**
     * Returns these messages and a text of the person.
     *
     * @param text the text
     * @return the longer messages
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptMessages andUser(@NotNull final String text) {
        return this.plus(new PromptMessage(PromptMessage.Role.USER, Objects.requireNonNull(text, "text"), null));
    }

    /**
     * Returns these messages and a text of the model.
     *
     * @param text the text
     * @return the longer messages
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptMessages assistant(@NotNull final String text) {
        return this.plus(new PromptMessage(PromptMessage.Role.ASSISTANT, Objects.requireNonNull(text, "text"),
                null));
    }

    /**
     * Returns these messages and an attached resource, given by the person.
     *
     * @param resource the resource
     * @return the longer messages
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public PromptMessages resource(@NotNull final ResourceUri resource) {
        return this.plus(new PromptMessage(PromptMessage.Role.USER, null,
                Objects.requireNonNull(resource, "resource")));
    }

    /**
     * Returns the messages.
     *
     * @return the messages in order
     */
    @NotNull
    @Unmodifiable
    public List<PromptMessage> messages() {
        return this.messages;
    }

    /**
     * Compares the messages.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} holds equal messages in the same order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final PromptMessages messages && this.messages.equals(messages.messages);
    }

    /**
     * Returns a hash code over the messages.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return this.messages.hashCode();
    }

    /**
     * Returns a short description that names the number of messages.
     *
     * @return for example {@code PromptMessages[2 messages]}
     */
    @NotNull
    @Override
    public String toString() {
        return "PromptMessages[" + this.messages.size() + " messages]";
    }

    /**
     * Returns these messages and one more.
     *
     * @param message the message
     * @return the longer messages
     */
    @NotNull
    private PromptMessages plus(@NotNull final PromptMessage message) {
        final List<PromptMessage> longer = new ArrayList<>(this.messages);
        longer.add(message);
        return new PromptMessages(List.copyOf(longer));
    }
}
