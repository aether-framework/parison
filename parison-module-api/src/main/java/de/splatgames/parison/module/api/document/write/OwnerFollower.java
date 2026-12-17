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

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps what a document holds for other documents in step with their lives, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#followsOwners(OwnerFollower)}.
 *
 * <p>A document often keeps rows that belong to documents of other types or modules: a translation table keeps the
 * name of a character, a sound bank the barks of an enemy. When such an owner goes to the trash, comes back from it or
 * is removed for good, the rows have to say so, on every path the platform offers: a deletion in the explorer, a
 * module action, a restore from the trash, the end of the trash's undo window and an archive import that replaces the
 * project. Parison calls the follower of every document of the type in the project, in the same transaction as the
 * owner's change, and stores what it returns as a change of that document; a follower never has to watch for these
 * paths itself.
 * <pre>{@code
 * spec.followsOwners((bank, change) -> switch (change.fate()) {
 *     case TRASHED -> bank.markOwners(change.documents(), true);
 *     case RESTORED -> bank.markOwners(change.documents(), false);
 *     case REMOVED -> bank.releaseOwners(change.documents());
 * });
 * }</pre>
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The follower is pure and fast and called from any thread. It returns {@code content} itself, or an equal
 *       value, when nothing of it belongs to the changed documents; Parison then stores nothing.</li>
 *   <li>The change is the platform's, not a person's edit: the type's guards are not asked, since a guard that keeps
 *       people from retiring or removing owned rows must not keep the platform from it. The change is recorded in the
 *       document's history under the person whose action caused it.</li>
 *   <li>{@link OwnerChange.Fate#REMOVED} is final: the owner and its id never come back. Release what belonged to it,
 *       so a person may keep or delete it like anything of their own; never drop content a person wrote.</li>
 *   <li>A document of the type that comes back from the trash itself is told what is true then of every owner it names
 *       with {@link de.splatgames.parison.module.api.reference.ReferenceKind#OWNER}, so the follower may hear of a
 *       fate it has seen before and returns an equal value for it.</li>
 *   <li>A follower that throws leaves its document as it was; the owner's change is stored all the same.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface OwnerFollower<T> {

    /**
     * Returns the content after documents it holds rows for changed their lives.
     *
     * @param content the stored content
     * @param change  which documents changed, and how
     * @return the content to store; {@code content} or an equal value if nothing of it belongs to those documents
     */
    @NotNull
    T follow(@NotNull final T content, @NotNull final OwnerChange change);

    /**
     * Returns the content with rows copied for other owners, when documents that stay take over what they were given
     * by documents that leave.
     *
     * <p>Copy each row whole, with everything people wrote into it, under {@link RowCopy#copy()}, and leave the
     * source as it is: its owner may come back. A row to copy that the content does not hold is passed over. Parison
     * refuses the deletion when a row it holds was not copied, so a follower of a type whose rows are referred to by
     * their id overrides this method.
     *
     * @param content the stored content
     * @param copies  the rows to copy, all of them kept by this document
     * @return the content to store; as it is here, {@code content} itself
     */
    @NotNull
    default T copy(@NotNull final T content, @NotNull final List<RowCopy> copies) {
        return content;
    }
}
