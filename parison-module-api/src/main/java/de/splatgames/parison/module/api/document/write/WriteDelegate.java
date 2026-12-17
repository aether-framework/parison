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

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Hands the right to write some places of a document to the people who may change another document, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#writesGovernedBy(WriteDelegate)}.
 *
 * <p>Some values of a document belong to another document as its editor shows it, such as the source text of a
 * string that names a character: whoever may change the character may write that text, even without the right to
 * change the table that holds it. For every value a write changes, Parison asks the delegate which document governs
 * it. A change is stored when the writer may change the document, or when every value it changes is governed by a
 * document the writer may change; in a document whose scopes leave the writer out of a value, the governing
 * document's right stands in for that value as well. Everything else is refused as before.
 *
 * <pre>{@code
 * spec.writesGovernedBy((content, place) -> place.isWithin(CAPTION)
 *         ? Optional.of(content.illustration())
 *         : Optional.empty());
 * }</pre>
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The delegate is pure and fast: it is called inside the write's transaction, from any thread.</li>
 *   <li>It answers from the content as the write would store it, so a value cannot name its own governor: a change
 *       that moves a value to another governor changes that governor's reference, which the delegate must answer as
 *       governed by the document itself.</li>
 *   <li>Delegation widens the right to change values, and, where {@link #addedBy} names a document, the right to add
 *       whole elements, such as the row of a new line. Nobody removes or reorders elements by it, and who may read the
 *       document, add or delete documents and run actions is decided as before.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface WriteDelegate<T> {

    /**
     * Returns the document whose right to change governs a place, when it does instead of the document's own.
     *
     * @param content the content as the write would store it
     * @param place   a leaf value the write changes
     * @return the governing document, or empty if the document's own rights govern the place
     */
    @NotNull
    Optional<DocumentRef> governedBy(@NotNull final T content, @NotNull final DocumentPath place);

    /**
     * Returns the document whose right to change lets a writer add a whole element, such as a row of a list, with every
     * value it holds.
     *
     * <p>It is asked only for an element with an id that the stored content does not have. The element names its
     * governor itself, so a delegate that answers here needs a {@linkplain EditGuard guard} that decides who may add
     * such an element at all; otherwise a writer adds what they like by naming a document of their own.
     *
     * @param content the content as the write would store it
     * @param element the place of the added element, which ends in its id
     * @return the governing document, or empty if adding the element needs the right to change the document itself,
     *         which is the default
     */
    @NotNull
    default Optional<DocumentRef> addedBy(@NotNull final T content, @NotNull final DocumentPath element) {
        return Optional.empty();
    }
}
