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

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The code of an action: reads what it needs through its {@link ActionCall}, adds the edits it makes to
 * {@link ActionCall#edits()} and returns its output.
 *
 * <p>A module declares the provider with {@link ModuleSpec#action(ActionRef, ActionProvider)}, usually as an instance
 * of a class of its own or a method reference. Use an action for work the browser cannot do alone or must not be
 * trusted with: a change that must be checked against other documents, a key that must stay unique in the project, a
 * computation over many documents.
 *
 * <h2>Edits, not writes</h2>
 * An action never writes. It adds edits to its call, each naming the value it read, and the host applies them when the
 * provider returns, under the person's rights and the project's rules, exactly as it applies a tool's edits: it refuses
 * one whose value changed since it was read, records the history, and applies all edits of the call or none.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The provider is called once per call and reads only through the call it receives.</li>
 *   <li>An {@link ActionFailure} ends the call with the failure's message, written for the person, and applies no
 *       edit; use it for input the person can correct.</li>
 *   <li>Any other exception, a {@link LinkageError} or a {@code null} output ends the call as failed, applies no edit
 *       and is reported against the module; the person learns only that the action failed.</li>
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
 * @see ActionCall
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ActionProvider<I extends Record, O extends Record> {

    /**
     * Runs the action for one call.
     *
     * @param call the input, what the person may read, the edits to fill and the nested actions
     * @return the output, sent to the browser as JSON
     * @throws ActionFailure if the input names something the action cannot work on; the message tells the person what
     *                       to change
     */
    @NotNull
    O run(@NotNull final ActionCall<I> call) throws ActionFailure;
}
