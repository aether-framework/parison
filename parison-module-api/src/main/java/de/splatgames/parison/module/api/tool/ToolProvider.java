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
package de.splatgames.parison.module.api.tool;

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The code of a tool: reads what it needs through its {@link ToolCall} and returns a result and the edits it proposes.
 *
 * <p>A module declares the provider with {@link ModuleSpec#tool(ToolRef, ToolProvider)}, usually as an instance of a
 * class of its own:
 * {@snippet lang=java id=implementTool :
 * public final class SetTermsTool implements ToolProvider<SetTerms, SetResult> {
 *
 *     public SetTermsTool() {
 *     }
 *
 *     @NotNull
 *     @Override
 *     public ToolResult<SetResult> call(@NotNull final ToolCall<SetTerms> call) throws ToolFailure {
 *         final ToolEdits edits = call.edits();
 *         final DocumentRef glossary = DocumentRef.of(call.input().glossary());
 *         for (final SetTerms.Item item : call.input().items()) {
 *             final DocumentPath text = DocumentPath.ROOT.property("terms").element(item.term())
 *                     .property("translations").property(item.language());
 *             edits.setText(glossary, text, item.replaces().orElse(null), item.text());
 *         }
 *         return ToolResult.of(new SetResult(call.input().items().size()), edits);
 *     }
 * }
 * }
 *
 * <h2>Edits, not writes</h2>
 * A tool never writes. It returns {@linkplain ToolCall#edits() edits}, each naming the value it read, and the host
 * applies them: it checks every edit against the person's rights, the agent's grant and the project's rules, decides
 * by the agent's mode whether it is stored or waits as a suggestion, refuses one whose value changed since the agent
 * read it and names who changed it, records the history with person, agent and call, and applies all edits of a call
 * or none. None of that can be skipped, and a tool need not know it exists.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The provider is called once per call. It reads only through the call it receives, which shows only what the
 *       caller may see.</li>
 *   <li>A {@link ToolFailure} ends the call with the failure's message, written for the agent, and applies no edit;
 *       use it for input the agent can correct ("there is no table with the id ...").</li>
 *   <li>Any other exception, a {@link LinkageError} or a {@code null} result ends the call as failed, applies no edit
 *       and is reported against the module; the agent learns only that the tool failed.</li>
 *   <li>A tool whose {@linkplain ToolSpec#intent(ToolIntent) intent} is {@link ToolIntent#READ} returns no edits.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The provider is called from any thread, also for several calls at once, and must be thread-safe; a class without
 * fields is. The call it receives is confined to the provider's thread.
 *
 * @param <I> the input record
 * @param <O> the output record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolCall
 * @see ToolResult
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ToolProvider<I extends Record, O extends Record> {

    /**
     * Runs the tool for one call.
     *
     * @param call the input, what the caller may read, and the edits to fill
     * @return the result, with the edits the tool proposes
     * @throws ToolFailure if the input names something the tool cannot work on; the message tells the agent what to
     *                     change
     */
    @NotNull
    ToolResult<O> call(@NotNull final ToolCall<I> call) throws ToolFailure;
}
