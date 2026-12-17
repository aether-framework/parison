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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A rule every change of a document of a type must keep, its creation with content included, judged against the
 * other documents of the project, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#guard(ProjectGuard)}.
 *
 * <p>It is an {@link EditGuard} that may also look the project up: Parison asks it on the same writes and refuses a
 * write it answers with a sentence the same way, with {@code 409} and that sentence, storing nothing. Next to the
 * content before and after the change, {@link GuardedEdit} carries the document's reference and the project's other
 * documents as the writer may read them, so a rule that spans documents, such as a chain of documents that must not
 * loop back to the one being changed, is refused before it is stored:
 * <pre>{@code
 * spec.guard(edit -> edit.before().parent().equals(edit.after().parent())
 *         || !Chains.reaches(edit.documents().documents(DECK), edit.after().parent(), edit.document())
 *         ? null
 *         : "A deck cannot be filed under itself, not even through other decks. Nothing was changed.");
 * }</pre>
 * <h2>Rules</h2>
 * <ul>
 *   <li>The rules of {@link EditGuard} apply: the guard is pure and fast, says what may not change and ends with
 *       "Nothing was changed.", and a guard that throws refuses the write.</li>
 *   <li>The project is read as it is stored before the change, and only as far as the writer may read it: a document
 *       the writer does not see is not listed, so the guard cannot reveal it. The changed document itself is listed
 *       with its stored content; judge it by {@link GuardedEdit#after()}. Documents stored in parts are not
 *       listed.</li>
 *   <li>A creation with content is asked too, as a change from the type's initial content, and
 *       {@link GuardedEdit#creation()} tells it: nothing was stored before it, so a rule that keeps what the document
 *       held lets a creation pass.</li>
 *   <li>The documents are read only when the guard first asks for a type, so a guard that decides from the content
 *       alone costs nothing more than an {@link EditGuard}.</li>
 *   <li>Two writes made at the same moment each see the project without the other; a rule that two such writes can
 *       break together still needs a check that reports what is stored.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface ProjectGuard<T> {

    /**
     * Says why a change breaks the type's rules, or nothing if it keeps them.
     *
     * @param edit the change, with the document's reference and the project as the writer may read it
     * @return the sentence to show, or {@code null} if the change may be stored
     */
    @Nullable
    String refusal(@NotNull final GuardedEdit<T> edit);

    /**
     * Returns the guard that asks an {@link EditGuard}, which reads no other document.
     *
     * @param <T>   the Java type of the document content
     * @param guard the guard that compares the content alone
     * @return a guard that answers as {@code guard} does
     * @throws NullPointerException if {@code guard} is {@code null}
     */
    @NotNull
    static <T> ProjectGuard<T> of(@NotNull final EditGuard<T> guard) {
        Objects.requireNonNull(guard, "guard");
        return edit -> guard.refusal(edit.before(), edit.after(), edit.source());
    }
}
