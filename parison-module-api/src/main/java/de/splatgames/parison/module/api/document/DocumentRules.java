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


package de.splatgames.parison.module.api.document;

import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.EditGuard;
import de.splatgames.parison.module.api.document.write.LettingGo;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.document.write.WriteDelegate;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.List;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rules a document type declares about its documents in a project: checks, export views, whether there is only
 * one, keys that must be unique, and who changes and sees what, as {@link DocumentDefinition#rules()} holds them.
 *
 * <p>Instances are immutable and thread-safe as far as the checks, mappers and key functions are.
 *
 * @param <T>           the Java type of the document content
 * @param checks        the document checks, in declaration order
 * @param exportViews   the export views, in declaration order, each name once
 * @param onePerProject whether a project holds at most one document of the type
 * @param uniqueKeys    the keys unique across the type's documents in a project, in declaration order, each name once
 * @param guard         the rule every change of a document must keep, or {@code null} for none; a type that declares an
 *                      {@link EditGuard} holds it as a {@link ProjectGuard#of(EditGuard) project guard}
 * @param delegate      the documents whose right to change governs places of a document, or {@code null} for none
 * @param visibility    the documents whose right to read decides which rows are seen, or {@code null} for none
 * @param follower      what follows the lives of the documents rows belong to, or {@code null} for none
 * @param contentFollower what follows the content of the documents rows belong to, or {@code null} for none
 * @param finder        finds references no codec marks, or {@code null} for none
 * @param heldBy        the references that keep a document of the type from being deleted without a word, in
 *                      declaration order
 * @param lettingGo     what lets a document of the type go on without others it is built on, or {@code null} for none
 * @param namedAfterModules whether other modules make documents of the type and name them after themselves
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentSpec#check(DocumentCheck)
 * @see DocumentSpec#exportView(de.splatgames.parison.module.api.format.view.ExportViewRef, String,
 *      de.splatgames.parison.module.api.format.view.ExportViewMapper)
 * @see DocumentSpec#onePerProject()
 * @see DocumentSpec#uniqueKeys(String, java.util.function.Function)
 * @see DocumentSpec#guard(EditGuard)
 * @see DocumentSpec#guard(ProjectGuard)
 * @see DocumentSpec#writesGovernedBy(WriteDelegate)
 * @see DocumentSpec#rowsVisible(RowVisibility)
 * @see DocumentSpec#followsOwners(OwnerFollower)
 * @see DocumentSpec#followsContent(ContentFollower)
 * @see DocumentSpec#findsReferences(ReferenceFinder)
 * @see DocumentSpec#heldBy(de.splatgames.parison.module.api.reference.ReferenceKind...)
 * @see DocumentSpec#letsGo(LettingGo)
 * @see DocumentSpec#namedAfterModules()
 */
public record DocumentRules<T>(@NotNull @Unmodifiable List<DocumentCheck<T>> checks,
                               @NotNull @Unmodifiable List<ExportViewDefinition<T, ?>> exportViews,
                               boolean onePerProject,
                               @NotNull @Unmodifiable List<UniqueKey<T>> uniqueKeys,
                               @Nullable ProjectGuard<T> guard,
                               @Nullable WriteDelegate<T> delegate,
                               @Nullable RowVisibility<T> visibility,
                               @Nullable OwnerFollower<T> follower,
                               @Nullable ContentFollower<T, ?> contentFollower,
                               @Nullable ReferenceFinder finder,
                               @NotNull @Unmodifiable List<ReferenceKind> heldBy,
                               @Nullable LettingGo<T> lettingGo,
                               boolean namedAfterModules) {

    /**
     * Creates rules without a follower of owners, for a type whose documents people name.
     *
     * @param checks        the document checks, in declaration order
     * @param exportViews   the export views, in declaration order, each name once
     * @param onePerProject whether a project holds at most one document of the type
     * @param uniqueKeys    the unique keys, in declaration order, each name once
     * @param guard         the rule every change of a document must keep, or {@code null} for none
     * @param delegate      the documents whose right to change governs places of a document, or {@code null} for none
     * @param visibility    the documents whose right to read decides which rows are seen, or {@code null} for none
     * @throws NullPointerException if a list or an element is {@code null}
     */
    public DocumentRules(@NotNull final List<DocumentCheck<T>> checks,
                         @NotNull final List<ExportViewDefinition<T, ?>> exportViews,
                         final boolean onePerProject,
                         @NotNull final List<UniqueKey<T>> uniqueKeys,
                         @Nullable final ProjectGuard<T> guard,
                         @Nullable final WriteDelegate<T> delegate,
                         @Nullable final RowVisibility<T> visibility) {
        this(checks, exportViews, onePerProject, uniqueKeys, guard, delegate, visibility, null, null, null, List.of(),
                null, false);
    }

    /**
     * Creates rules that set nobody's rights apart.
     *
     * @param checks        the document checks, in declaration order
     * @param exportViews   the export views, in declaration order, each name once
     * @param onePerProject whether a project holds at most one document of the type
     * @param uniqueKeys    the unique keys, in declaration order, each name once
     * @throws NullPointerException if a list or an element is {@code null}
     */
    public DocumentRules(@NotNull final List<DocumentCheck<T>> checks,
                         @NotNull final List<ExportViewDefinition<T, ?>> exportViews,
                         final boolean onePerProject,
                         @NotNull final List<UniqueKey<T>> uniqueKeys) {
        this(checks, exportViews, onePerProject, uniqueKeys, null, null, null, null, null, null, List.of(), null,
                false);
    }

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentRules {
        checks = List.copyOf(checks);
        exportViews = List.copyOf(exportViews);
        uniqueKeys = List.copyOf(uniqueKeys);
        heldBy = List.copyOf(heldBy);
    }

    /**
     * Returns the rules of a type that declares none.
     *
     * @param <T> the Java type of the document content
     * @return no checks, no views, any number of documents, no unique keys
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static <T> DocumentRules<T> none() {
        return new DocumentRules<>(List.of(), List.of(), false, List.of());
    }
}
