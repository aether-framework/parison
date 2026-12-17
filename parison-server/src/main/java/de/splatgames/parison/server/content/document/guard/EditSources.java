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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.write.EditSource;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Carries the module whose action or tool makes the writes of the current work, for the edit guards of the types it
 * writes.
 *
 * <p>The module's edits pass through stages that no longer know who made them, such as value patches and suggestions,
 * before the document service stores them; the work binds the source once around all of it, and the document service
 * reads it when it asks a type's guard. Work that binds nothing is a direct write: a person's save in an editor, an
 * import, a restore.
 *
 * <p>Work in which several modules write, such as an action whose nested actions belong to other modules, binds a
 * source per document as well: every document written by one module alone is that module's write, so the guard of a
 * table judges the rows its own module added, even if the caller links them from a document of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EditSources {

    /**
     * The source of the current work, where one is bound.
     */
    @NotNull
    private static final ScopedValue<EditSource> BOUND = ScopedValue.newInstance();

    /**
     * The sources of single documents of the current work, by document id, where they are bound.
     */
    @NotNull
    private static final ScopedValue<Map<String, EditSource>> BY_DOCUMENT = ScopedValue.newInstance();

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private EditSources() {
    }

    /**
     * Runs work whose writes a source makes.
     *
     * @param <T>    the result
     * @param <X>    what the work throws
     * @param source the source
     * @param task   the work
     * @return what the work returns
     * @throws X if the work throws it
     * @throws NullPointerException if an argument or the result is {@code null}
     */
    @NotNull
    public static <T, X extends Throwable> T call(@NotNull final EditSource source,
                                                  @NotNull final ScopedValue.CallableOp<T, X> task) throws X {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(task, "task");
        return Objects.requireNonNull(ScopedValue.where(BOUND, source).call(task), "result");
    }

    /**
     * Runs work whose writes a source makes, apart from documents a source of their own writes.
     *
     * @param <T>        the result
     * @param <X>        what the work throws
     * @param source     the source of every document {@code byDocument} does not name
     * @param byDocument the sources of single documents, by document id
     * @param task       the work
     * @return what the work returns
     * @throws X if the work throws it
     * @throws NullPointerException if an argument or the result is {@code null}
     */
    @NotNull
    public static <T, X extends Throwable> T call(@NotNull final EditSource source,
                                                  @NotNull final Map<String, EditSource> byDocument,
                                                  @NotNull final ScopedValue.CallableOp<T, X> task) throws X {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(task, "task");
        return Objects.requireNonNull(ScopedValue.where(BOUND, source)
                .where(BY_DOCUMENT, Map.copyOf(Objects.requireNonNull(byDocument, "byDocument"))).call(task), "result");
    }

    /**
     * Returns the source of a write of one document in the current work.
     *
     * @param documentId the document's id
     * @return the document's own bound source, else the source of the work, or {@link EditSource#direct()} if none
     *         is bound
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @NotNull
    public static EditSource current(@NotNull final String documentId) {
        Objects.requireNonNull(documentId, "documentId");
        if (BY_DOCUMENT.isBound()) {
            final EditSource own = BY_DOCUMENT.get().get(documentId);
            if (own != null) {
                return own;
            }
        }
        return current();
    }

    /**
     * Returns the source of the current work.
     *
     * @return the bound source, or {@link EditSource#direct()} if none is bound
     */
    @NotNull
    public static EditSource current() {
        return BOUND.isBound() ? BOUND.get() : EditSource.direct();
    }

    /**
     * Returns the source a stored module id names.
     *
     * @param moduleId the module id, or {@code null} or blank for a direct write
     * @return the source
     */
    @NotNull
    public static EditSource of(@Nullable final String moduleId) {
        return moduleId == null || moduleId.isBlank() ? EditSource.direct() : EditSource.of(ModuleId.of(moduleId));
    }
}
