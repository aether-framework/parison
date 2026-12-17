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

package de.splatgames.parison.module.api.format;

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.ToIntBiFunction;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A read-only view of the documents of one project, by document type.
 *
 * <p>A format reaches it through {@link FormatContext#project()}. Its main use is a contribution that needs its own
 * module's data while its host exports: a column contributed to another module's export reads the contributor's own
 * documents here and refers to the host's items by their stable ids.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A module reads only documents of its own types here. Another module's data reaches it only through what that
 *       module's extension points pass, so the other module can change its data versions without breaking it.</li>
 *   <li>{@link #documents(DocumentType)} lists the documents of the type in the project, ordered by name and then by
 *       id, with their content in the current data version. A type of a module that is not enabled in the project,
 *       or not installed, gives an empty list.</li>
 *   <li>Documents are read when first asked for; a document that cannot be read is left out.</li>
 *   <li>{@link #uses(ReferenceKind, String)} counts beyond the view, in numbers only, where the view can.</li>
 * </ul>
 *
 * <p>Implementations are confined to the export they belong to. Parison implements the interface; a format's tests
 * use {@link #of(Collection)}, {@link #of(Collection, ToIntBiFunction)} or {@link #none()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatContext
 */
@ApiStatus.NonExtendable
public interface ProjectDocuments {

    /**
     * Returns the documents of one type.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the documents of the type in the project, in the order of the class comment
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type);

    /**
     * Returns one document by its id.
     *
     * <p>The default looks the id up in {@link #documents(DocumentType)}; the server reads the one document alone, so
     * a change of one document costs the same in a project with thousands of its type.
     *
     * @param <T>      the Java type of the content
     * @param type     the document type
     * @param document the document's id
     * @return the document, or empty if {@link #documents(DocumentType)} does not list it
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    default <T> Optional<ProjectDocument<T>> find(@NotNull final DocumentType<T> type,
                                                 @NotNull final DocumentRef document) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(document, "document");
        return this.documents(type).stream().filter(candidate -> candidate.id().equals(document.id())).findFirst();
    }

    /**
     * Counts the documents that use one target of a reference kind of the asking module, also those the person cannot
     * see and those in the trash, without naming any of them.
     *
     * <p>A {@link ProjectGuard} asks this before it lets a change remove
     * something other documents still use: the documents it can read tell what the person sees, and the difference
     * to this count is what they cannot see, which the guard may report as a number only. A document counts once,
     * however often it uses the target; the references the host indexed are counted, as
     * {@link de.splatgames.parison.module.api.document.DocumentSpec#findsReferences} found them, and those of comments
     * are not. A document in the trash counts as long as it can be restored.
     *
     * <p>The default answers empty: the view cannot count. Parison answers in the views it hands to an edit guard, for
     * the kinds of the module whose guard asks; other views, such as an export's, answer empty.
     *
     * <pre>{@code
     * // In a guard: a thread that moments the person cannot see still use stays.
     * int seen = (int) edit.documents().documents(POINT).stream().filter(point -> usesThread(point, id)).count();
     * edit.documents().uses(THREAD, id).ifPresent(all -> {
     *     if (all > seen) {
     *         refusal.set("Used by " + (all - seen) + " moments you cannot see.");
     *     }
     * });
     * }</pre>
     *
     * @param kind   a reference kind of the asking module
     * @param target the target, as the module's reference finder reports it
     * @return the number of documents, or empty if this view cannot count or the kind is another module's
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    default OptionalInt uses(@NotNull final ReferenceKind kind, @NotNull final String target) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        return OptionalInt.empty();
    }

    /**
     * Returns a view without documents.
     *
     * @return the empty view
     */
    @NotNull
    @Contract(pure = true)
    static ProjectDocuments none() {
        return of(List.of());
    }

    /**
     * Returns a view of exactly the given documents, for a format's tests.
     *
     * @param documents the documents, of any types; copied
     * @return the view; {@link #documents(DocumentType)} lists the given documents of the type, ordered by name and
     *         then by id
     * @throws NullPointerException if {@code documents} is {@code null} or contains {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    static ProjectDocuments of(@NotNull final Collection<? extends ProjectDocument<?>> documents) {
        return new HeldDocuments(List.copyOf(Objects.requireNonNull(documents, "documents")), null);
    }

    /**
     * Returns a view of exactly the given documents that counts uses as given, for a guard's tests.
     *
     * <p>Unlike Parison, the view does not check whose kind it is asked about.
     *
     * <pre>{@code
     * // Two moments use the thread, and the person sees one of them.
     * ProjectDocuments documents = ProjectDocuments.of(List.of(seenMoment), (kind, target) -> 2);
     * }</pre>
     *
     * @param documents the documents, of any types; copied
     * @param uses      what {@link #uses(ReferenceKind, String)} answers for a kind and a target; it must not be
     *                  negative
     * @return the view; {@link #documents(DocumentType)} lists the given documents of the type, ordered by name and
     *         then by id
     * @throws NullPointerException if an argument is {@code null} or {@code documents} contains {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _ -> new")
    static ProjectDocuments of(@NotNull final Collection<? extends ProjectDocument<?>> documents,
                               @NotNull final ToIntBiFunction<? super ReferenceKind, ? super String> uses) {
        return new HeldDocuments(List.copyOf(Objects.requireNonNull(documents, "documents")),
                Objects.requireNonNull(uses, "uses"));
    }
}
