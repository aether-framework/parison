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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Runs an action inside a running action call, so one action can build on another without a second round trip and
 * with one all-or-none set of edits.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The action belongs to the calling module or to a module it {@linkplain
 *       de.splatgames.parison.module.api.ModuleSpec#dependsOn depends on}; any other is refused with an
 *       {@link ActionFailure}.</li>
 *   <li>The nested action sees the same caller, project and documents as the outer call, and its edits join the outer
 *       call's: they are applied together when the outer action returns, or not at all.</li>
 *   <li>An action that runs itself again, directly or through others, deeper than
 *       {@value #MAX_DEPTH} levels is refused with an {@link ActionFailure}, so a cycle ends instead of running
 *       forever.</li>
 *   <li>The input passes through the action's codec as it does from the browser, so the nested action sees what the
 *       browser would have sent.</li>
 * </ul>
 *
 * <p>Instances are confined to the provider's thread. Parison implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionCall#actions()
 */
@ApiStatus.NonExtendable
public interface Actions {

    /**
     * The most levels of actions running inside each other in one call.
     */
    int MAX_DEPTH = 8;

    /**
     * Runs an action inside the current call.
     *
     * @param <I>    the input record
     * @param <O>    the output record
     * @param action the action to run
     * @param input  its input
     * @return the action's output
     * @throws ActionFailure        if the action refuses the input, is not one this call may run, or runs too deep
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    <I extends Record, O extends Record> O run(@NotNull final ActionRef<I, O> action, @NotNull final I input)
            throws ActionFailure;
}
