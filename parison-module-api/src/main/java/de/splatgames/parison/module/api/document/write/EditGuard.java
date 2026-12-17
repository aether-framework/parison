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

package de.splatgames.parison.module.api.document.write;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A rule every change of an existing document of a type must keep, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#guard(EditGuard)}.
 *
 * <p>Parison asks the guard before it stores any change of a document stored whole: a person's save, a change of
 * values by path from an agent or a module action, an import into an existing document, the acceptance of a
 * suggestion and the restore of an earlier state from the history. When the guard answers with a sentence, the write
 * is refused with {@code 409} and that sentence, and nothing of it is stored. The creation of a new document with
 * content, by a person, an agent or a module action, is asked as a change from the type's initial content, so it
 * brings nothing a save could not; an owner's restore of an archive is not asked and brings back what it holds. That
 * initial content was never stored: a rule that keeps what a document held is a {@link ProjectGuard}, which tells a
 * creation by {@link GuardedEdit#creation()}.
 *
 * <p>The guard compares the content before and after the change, both decoded with the type's codec and in the
 * current data version; {@code source} tells which module's action or tool produced the change, if any. A typical
 * guard keeps some values in the hands of one module:
 *
 * <pre>{@code
 * spec.guard((before, after, source) -> source.is(MY_MODULE) || before.owner().equals(after.owner())
 *         ? null
 *         : "The owner of a deck changes only through its owner's editor. Nothing was changed.");
 * }</pre>
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The guard is pure and fast: it is called inside the write's transaction, from any thread, and must neither
 *       block nor change anything.</li>
 *   <li>The sentence is shown to the person or the agent as it is: say what may not change and why, and end with
 *       "Nothing was changed."</li>
 *   <li>A guard that throws refuses the write as well, as a fault of the module.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface EditGuard<T> {

    /**
     * Says why a change breaks the type's rules, or nothing if it keeps them.
     *
     * @param before the content stored now
     * @param after  the content the change would store
     * @param source where the change comes from
     * @return the sentence to show, or {@code null} if the change may be stored
     */
    @Nullable
    String refusal(@NotNull final T before, @NotNull final T after, @NotNull final EditSource source);
}
