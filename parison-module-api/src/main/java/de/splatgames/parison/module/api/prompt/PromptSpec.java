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

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the declaration of one prompt, returned by {@link ModuleSpec#prompt(PromptRef, PromptProvider)}.
 *
 * <p>The title and the description are required, each declared once; completers are optional, one per argument. See
 * {@link PromptProvider} for an example.
 *
 * <p>Instances are confined to the thread that runs {@code define}. Parison implements the interface.
 *
 * @param <A> the argument record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptRef
 */
@ApiStatus.NonExtendable
public interface PromptSpec<A extends Record> {

    /**
     * Declares the name people see in their client's prompt list.
     *
     * @param title the name, for example {@code Review a glossary}; not blank, at most 64 characters, no line breaks
     * @return this specification
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    PromptSpec<A> title(@NotNull final String title);

    /**
     * Declares what the prompt asks the model to do, in a sentence.
     *
     * @param description the description; not blank, at most 1024 characters
     * @return this specification
     * @throws NullPointerException if {@code description} is {@code null}
     */
    @NotNull
    @Contract("_ -> this")
    PromptSpec<A> description(@NotNull final String description);

    /**
     * Declares how values of one argument are suggested while the person types.
     *
     * @param argument  the name of a component of the argument record
     * @param completer suggests values
     * @return this specification
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> this")
    PromptSpec<A> complete(@NotNull final String argument, @NotNull final ArgumentCompleter completer);
}
