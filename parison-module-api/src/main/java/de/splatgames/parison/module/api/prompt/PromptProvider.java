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
import de.splatgames.parison.module.api.tool.ToolFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Renders a prompt: turns the person's arguments into the messages the client sends to its model.
 *
 * <p>A module declares the provider with {@link ModuleSpec#prompt(PromptRef, PromptProvider)}:
 * {@snippet lang=java id=renderPrompt :
 * module.prompt(GlossaryApi.REVIEW, call -> PromptMessages
 *                 .user("Check the terms of this glossary for consistent translations into "
 *                         + call.input().language() + ", and suggest corrections.")
 *                 .resource(ResourceUri.document(call.project(), call.input().glossary())))
 *         .title("Review a glossary")
 *         .description("Asks the model to check one glossary's translations into one language");
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A prompt only writes text; it changes nothing. What the model does next goes through tools, with the agent's
 *       rights.</li>
 *   <li>The text is the module's own; it may include values from documents, which the client then shows its model.
 *       It never includes what the caller may not read.</li>
 *   <li>A {@link ToolFailure} answers the client with the failure's message; any other exception is reported against
 *       the module.</li>
 * </ul>
 *
 * <p>The provider is called from any thread and must be thread-safe.
 *
 * @param <A> the argument record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptRef
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface PromptProvider<A extends Record> {

    /**
     * Renders the prompt for one request.
     *
     * @param call the arguments and what the caller may read
     * @return the messages, at least one
     * @throws ToolFailure if an argument names something that does not exist; the message tells the person what to
     *                     change
     */
    @NotNull
    PromptMessages render(@NotNull final PromptCall<A> call) throws ToolFailure;
}
