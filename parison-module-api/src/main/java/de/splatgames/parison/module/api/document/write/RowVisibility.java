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
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Lets rows of a document follow the visibility of other documents, declared with
 * {@link de.splatgames.parison.module.api.document.DocumentSpec#rowsVisible(RowVisibility)}.
 *
 * <p>A row that belongs to another document, such as the string of a character in a translation table, is seen only
 * by whoever may read that document. Parison applies this everywhere the document's content leaves the server for
 * a person or an agent: reads in editors, through agents' tools and resources and module actions, exports, the content
 * history and suggestions. It also keeps every write from losing a hidden row: before a save of the whole content is
 * stored, {@link #kept} puts the rows the writer could not see back, and a write that would still change a value of
 * a hidden row is refused, so a save by someone who never saw a row never drops or changes it.
 *
 * <p>A document that is in the trash is read by whoever read it before it went there. Of a document that is gone for
 * good nobody has the right to read any more: what is left of it is shown only to the people who administer the
 * project, so its rows never turn visible because it was deleted.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Every method is pure and fast, called from any thread.</li>
 *   <li>{@link #shown} removes exactly the places {@link #governedBy} names a hidden document for, and nothing
 *       else.</li>
 *   <li>{@link #formerGovernor} lets the history of a row that is gone stay as hidden as the row was.</li>
 *   <li>{@link #kept} returns {@code written} with every row of {@code stored} that is hidden from the writer, as it
 *       is stored, in its place; what {@code written} holds for a hidden row is ignored.</li>
 * </ul>
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface RowVisibility<T> {

    /**
     * Returns the document whose right to read decides whether a place is seen.
     *
     * @param content the content that holds the place
     * @param place   a place of the content, a leaf or a row
     * @return the deciding document, or empty if everyone who may read this document sees the place
     */
    @NotNull
    Optional<DocumentRef> governedBy(@NotNull final T content, @NotNull final DocumentPath place);

    /**
     * Returns the content as a reader sees it.
     *
     * @param content the stored content
     * @param mayRead whether the reader may read a document
     * @return the content without the rows hidden from the reader
     */
    @NotNull
    T shown(@NotNull final T content, @NotNull final Predicate<DocumentRef> mayRead);

    /**
     * Returns the content to store for a writer who saw only part of it.
     *
     * @param stored  the content stored now
     * @param written the content the writer sends
     * @param mayRead whether the writer may read a document
     * @return {@code written} with the rows of {@code stored} hidden from the writer put back
     */
    @NotNull
    T kept(@NotNull final T stored, @NotNull final T written, @NotNull final Predicate<DocumentRef> mayRead);

    /**
     * Returns what is known of the document that governed a row which is no longer in the content, from what the
     * content history recorded of it.
     *
     * <p>A reader who may not read the governing document must not read the history of its rows either, also not
     * after the row was removed, and also not after the last hidden row was removed and every row that is left is
     * visible. The history of an ordinary removed row, one that no document governs, stays open: it is the way back to
     * a text that was deleted by mistake.
     *
     * <p>The default knows nothing, which leaves the history of removed rows as it is without this method: hidden from
     * a reader who does not see every row, open to one who does.
     *
     * <p>An implementation asks {@code recorded} for the value last recorded at a place of the removed row, as its
     * last change left it (the value it had before the change if the change removed it); the row is recorded either
     * leaf by leaf or as a whole, so look at the place of the governing document and, failing that, at the row.
     * {@snippet lang = java:
     * final Optional<JsonNode> owner = recorded.apply(row.property("owner").property("document"));
     * if (owner.isPresent()) {
     *     return Optional.of(new Former(Optional.of(DocumentRef.of(owner.get().stringValue()))));
     * }
     * return recorded.apply(row.property("key")).isPresent() ? Optional.of(new Former(Optional.empty()))
     *         : Optional.empty();
     *}
     *
     * @param row      the place of the removed row
     * @param recorded tells the value last recorded at a place of the document's history, empty if there is none
     * @return what is known: empty if the history holds nothing of the row, else its governing document or none
     */
    @NotNull
    default Optional<Former> formerGovernor(@NotNull final DocumentPath row,
                                            @NotNull final Function<DocumentPath, Optional<JsonNode>> recorded) {
        return Optional.empty();
    }

    /**
     * What the history knows of a removed row.
     *
     * @param governor the document that governed the row, empty if none did
     */
    record Former(@NotNull Optional<DocumentRef> governor) {
    }
}
