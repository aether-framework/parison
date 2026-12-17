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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * What an action receives for one call: everything a tool call offers, with the person who works in the browser as the
 * caller, and the module's other actions to run inside the same call.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Everything {@link ToolCall} promises holds: the input is decoded and its record's constructor has run, the
 *       documents are those the person may read, other modules are read through {@link #services()}, and the call is
 *       valid only while the provider runs.</li>
 *   <li>{@link #caller()} names the person; its agent is empty.</li>
 *   <li>The edits the provider adds to {@link #edits()} are applied when it returns normally, all of them or none,
 *       under the same checks as a tool's edits: the person's rights, the project's rules and the module's scopes. An
 *       {@link ActionFailure} or any other exception applies none of them.</li>
 *   <li>{@link #actions()} runs another action of the module, or of a module it depends on, inside this call: its
 *       edits join this call's edits and are applied together with them.</li>
 *   <li>{@link #callingModule()} names the module whose action or agent tool runs this action inside its own call;
 *       it is empty when browser code runs the action directly. An action declared
 *       {@link ActionSpec#nestedOnly() nested only} always has a calling module.</li>
 *   <li>{@link #rights(DocumentRef)} tells what the one who runs the call may do with any document of the project,
 *       whichever module it belongs to, without reading its content.</li>
 *   <li>{@link #elsewhere(DocumentType, Predicate)} tells whether a document that {@link #documents()} does not offer
 *       already holds what the action is about to make a second time.</li>
 * </ul>
 *
 * <h2>Acting for the calling module</h2>
 * An action that keeps something on behalf of another module's document, such as a text a character owns, checks that
 * the module asking is the one it acts for and that the document is one of that module's that the person may change:
 * {@snippet lang=java :
 * final ModuleId caller = call.callingModule().orElseThrow(
 *         () -> new ActionFailure("Only a module's own action keeps its texts; nothing was changed."));
 * if (!caller.equals(request.module())) {
 *     throw new ActionFailure(caller + " may keep texts only for itself; nothing was changed.");
 * }
 * final Optional<DocumentRights> owner = call.rights(request.document());
 * if (owner.isEmpty() || !owner.get().module().equals(caller) || !owner.get().mayChange()) {
 *     throw new ActionFailure("You may not change this document, so nothing was changed.");
 * }
 * }
 *
 * <p>Instances are confined to the provider's thread. Parison implements the interface.
 *
 * @param <I> the input record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionProvider
 */
@ApiStatus.NonExtendable
public interface ActionCall<I extends Record> extends ToolCall<I> {

    /**
     * Returns the actions this call may run inside itself.
     *
     * @return the runner of nested actions; its edits join this call's
     */
    @NotNull
    Actions actions();

    /**
     * Returns the module that runs this action inside one of its own calls.
     *
     * <p>That is the module of the action or the agent tool whose {@link #actions()} ran this one, which may be this
     * action's own module. A person's browser code that runs the action directly is no module: the call then has none.
     * An action that changes data other modules keep in its documents uses this to let each module change only its
     * own data, whatever the input claims. Parison always names the module; an implementation that cannot answers
     * empty, which such an action refuses.
     *
     * @return the calling module, or empty when the action runs at the top of a person's call
     */
    @NotNull
    default Optional<ModuleId> callingModule() {
        return Optional.empty();
    }

    /**
     * Tells what the one who runs the call may do with a document of the project.
     *
     * <p>The answer is the module the document belongs to and whether the person, or the agent the call runs for,
     * may change it, as the project's rules, folders and the agent's grant say now. It reads no content, so it answers
     * for documents of every module, not only for those {@link #documents()} offers. Parison always answers; an
     * implementation that cannot answers empty, which refuses rather than allows.
     *
     * @param document the document
     * @return the rights, or empty if the project holds no such document outside the trash or it may not be read
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    default Optional<DocumentRights> rights(@NotNull final DocumentRef document) {
        Objects.requireNonNull(document, "document");
        return Optional.empty();
    }
}
