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

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.comment.CommentAnchor;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.EditGuard;
import de.splatgames.parison.module.api.document.write.LettingGo;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.document.write.WriteDelegate;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked declaration of one document type, as part of a {@link ModuleDefinition}.
 *
 * <p>Instances are immutable and thread-safe as far as the declared codec, bootstrap and supplier are.
 *
 * @param <T>            the Java type of the document content
 * @param type           the document type
 * @param codec          the codec of the current data version, declared or derived
 * @param currentVersion the data version the codec reads and writes
 * @param bootstrap      registers the schemas and fixes of the document type
 * @param initial        supplies the content of a new document
 * @param formats        the export formats in declaration order, each name once
 * @param progress       computes the progress of a document's content, or {@code null} if the type reports none;
 *                       {@link #progressOf(Object)} calls it with the checks of the contract
 * @param displayName    the name users see for the type with its translations, empty if the module declares none
 * @param description    the one-line description of the type with its translations, empty if the module declares
 *                       none
 * @param queues         the work queues the module declares for the type, in declaration order, each id once; empty
 *                       if it declares none, in which case {@link #workQueues()} may still return the default queues
 * @param work           computes the open work of a document's content, or {@code null} if the type declares none;
 *                       {@link #workOf(Object, Consumer)} calls it with the checks of the contract
 * @param languages      how documents of the type work in the project's languages, or {@code null} if they do not;
 *                       {@link #languagesOf(Object)} and {@link #adoptLanguages(Object, ProjectLanguages)} call it
 *                       with the checks of the contract
 * @param initialFor     supplies the content of a new document from the project's languages, or {@code null} if the
 *                       type declares its initial content without them; {@link #newContent(ProjectLanguages)} calls
 *                       it, and {@code initial} then returns what it returns for {@link ProjectLanguages#none()}
 * @param parts          how documents of the type are stored in parts, or {@code null} if they are stored whole;
 *                       when present, {@code codec} is its {@linkplain DocumentParts#wholeCodec() whole form}
 * @param commentAnchor  where inside documents of the type comments may point, or {@code null} if comments are only
 *                       about whole documents
 * @param scopes         tells which scope values a change to a document of the type touches, or {@code null} if the
 *                       type touches no scope of the module
 * @param onlyThroughTools whether agents change documents of the type only through the module's own tools, never
 *                       through Parison's generic tools
 * @param rules          the checks, export views, single-document rule and unique keys of the type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentSpec
 */
public record DocumentDefinition<T>(@NotNull DocumentType<T> type,
                                    @NotNull Codec<T> codec,
                                    @NotNull DataVersion currentVersion,
                                    @NotNull DataFixerBootstrap bootstrap,
                                    @NotNull Supplier<? extends T> initial,
                                    @NotNull @Unmodifiable List<DocumentFormat<T>> formats,
                                    @Nullable Function<? super T, ? extends List<ProgressFacet>> progress,
                                    @NotNull Optional<LocalizedText> displayName,
                                    @NotNull Optional<LocalizedText> description,
                                    @NotNull @Unmodifiable List<WorkQueue> queues,
                                    @Nullable Function<? super T, ? extends List<WorkCount>> work,
                                    @Nullable DocumentLanguages<T> languages,
                                    @Nullable Function<? super ProjectLanguages, ? extends T> initialFor,
                                    @Nullable DocumentParts<T, ?> parts,
                                    @Nullable CommentAnchor<?> commentAnchor,
                                    @Nullable ScopeResolver scopes,
                                    boolean onlyThroughTools,
                                    @NotNull DocumentRules<T> rules) {

    /**
     * Creates a definition without checks, export views, single-document rule or unique keys.
     *
     * @param type             the document type
     * @param codec            the codec of the current data version
     * @param currentVersion   the data version the codec reads and writes
     * @param bootstrap        registers the schemas and fixes of the document type
     * @param initial          supplies the content of a new document
     * @param formats          the export formats in declaration order
     * @param progress         computes the progress, or {@code null} if the type reports none
     * @param displayName      the name users see for the type, empty if the module declares none
     * @param description      the one-line description of the type, empty if the module declares none
     * @param queues           the declared work queues in declaration order
     * @param work             computes the open work, or {@code null} if the type declares none
     * @param languages        how documents of the type work in languages, or {@code null} if they do not
     * @param initialFor       supplies the content of a new document from the project's languages, or {@code null}
     * @param parts            how documents of the type are stored in parts, or {@code null} if they are stored whole
     * @param commentAnchor    where comments may point, or {@code null} if only at whole documents
     * @param scopes           tells which scope values a change touches, or {@code null} if none
     * @param onlyThroughTools whether agents change documents of the type only through the module's own tools
     * @throws NullPointerException if a component other than the nullable ones is {@code null}, or {@code formats} or
     *                              {@code queues} contains {@code null}
     * @since 0.1.0
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<WorkQueue> queues,
                              @Nullable final Function<? super T, ? extends List<WorkCount>> work,
                              @Nullable final DocumentLanguages<T> languages,
                              @Nullable final Function<? super ProjectLanguages, ? extends T> initialFor,
                              @Nullable final DocumentParts<T, ?> parts,
                              @Nullable final CommentAnchor<?> commentAnchor,
                              @Nullable final ScopeResolver scopes,
                              final boolean onlyThroughTools) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, queues,
                work, languages, initialFor, parts, commentAnchor, scopes, onlyThroughTools, DocumentRules.none());
    }

    /**
     * Creates a definition whose type touches no scope and may be changed by every tool.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @param displayName    the name users see for the type, empty if the module declares none
     * @param description    the one-line description of the type, empty if the module declares none
     * @param queues         the declared work queues in declaration order
     * @param work           computes the open work, or {@code null} if the type declares none
     * @param languages      how documents of the type work in languages, or {@code null} if they do not
     * @param initialFor     supplies the content of a new document from the project's languages, or {@code null}
     * @param parts          how documents of the type are stored in parts, or {@code null} if they are stored whole
     * @param commentAnchor  where comments may point, or {@code null} if only at whole documents
     * @throws NullPointerException if a component other than {@code progress}, {@code work}, {@code languages},
     *                              {@code initialFor}, {@code parts} and {@code commentAnchor} is {@code null}, or
     *                              {@code formats} or {@code queues} contains {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<WorkQueue> queues,
                              @Nullable final Function<? super T, ? extends List<WorkCount>> work,
                              @Nullable final DocumentLanguages<T> languages,
                              @Nullable final Function<? super ProjectLanguages, ? extends T> initialFor,
                              @Nullable final DocumentParts<T, ?> parts,
                              @Nullable final CommentAnchor<?> commentAnchor) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, queues,
                work, languages, initialFor, parts, commentAnchor, null, false, DocumentRules.none());
    }

    /**
     * Creates a definition whose comments are only about whole documents.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @param displayName    the name users see for the type, empty if the module declares none
     * @param description    the one-line description of the type, empty if the module declares none
     * @param queues         the declared work queues in declaration order
     * @param work           computes the open work, or {@code null} if the type declares none
     * @param languages      how documents of the type work in languages, or {@code null} if they do not
     * @param initialFor     supplies the content of a new document from the project's languages, or {@code null}
     * @param parts          how documents of the type are stored in parts, or {@code null} if they are stored whole
     * @throws NullPointerException if a component other than {@code progress}, {@code work}, {@code languages},
     *                              {@code initialFor} and {@code parts} is {@code null}, or {@code formats} or
     *                              {@code queues} contains {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<WorkQueue> queues,
                              @Nullable final Function<? super T, ? extends List<WorkCount>> work,
                              @Nullable final DocumentLanguages<T> languages,
                              @Nullable final Function<? super ProjectLanguages, ? extends T> initialFor,
                              @Nullable final DocumentParts<T, ?> parts) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, queues,
                work, languages, initialFor, parts, null);
    }

    /**
     * Creates a definition of a type that is stored whole.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @param displayName    the name users see for the type, empty if the module declares none
     * @param description    the one-line description of the type, empty if the module declares none
     * @param queues         the declared work queues in declaration order
     * @param work           computes the open work, or {@code null} if the type declares none
     * @param languages      how documents of the type work in languages, or {@code null} if they do not
     * @param initialFor     supplies the content of a new document from the project's languages, or {@code null}
     * @throws NullPointerException if a component other than {@code progress}, {@code work}, {@code languages} and
     *                              {@code initialFor} is {@code null}, or {@code formats} or {@code queues} contains
     *                              {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<WorkQueue> queues,
                              @Nullable final Function<? super T, ? extends List<WorkCount>> work,
                              @Nullable final DocumentLanguages<T> languages,
                              @Nullable final Function<? super ProjectLanguages, ? extends T> initialFor) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, queues,
                work, languages, initialFor, null, null);
    }

    /**
     * Creates a definition whose initial content does not depend on the project's languages.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @param displayName    the name users see for the type, empty if the module declares none
     * @param description    the one-line description of the type, empty if the module declares none
     * @param queues         the declared work queues in declaration order
     * @param work           computes the open work, or {@code null} if the type declares none
     * @param languages      how documents of the type work in languages, or {@code null} if they do not
     * @throws NullPointerException if a component other than {@code progress}, {@code work} and {@code languages} is
     *                              {@code null}, or {@code formats} or {@code queues} contains {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<WorkQueue> queues,
                              @Nullable final Function<? super T, ? extends List<WorkCount>> work,
                              @Nullable final DocumentLanguages<T> languages) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, queues,
                work, languages, null);
    }

    /**
     * Creates a definition of a type that does not work in languages.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @param displayName    the name users see for the type, empty if the module declares none
     * @param description    the one-line description of the type, empty if the module declares none
     * @param queues         the declared work queues in declaration order
     * @param work           computes the open work, or {@code null} if the type declares none
     * @throws NullPointerException if a component other than {@code progress} and {@code work} is {@code null}, or
     *                              {@code formats} or {@code queues} contains {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description,
                              @NotNull final List<WorkQueue> queues,
                              @Nullable final Function<? super T, ? extends List<WorkCount>> work) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, queues,
                work, null);
    }

    /**
     * Creates a definition without a display name and description.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @throws NullPointerException if a component other than {@code progress} is {@code null} or {@code formats}
     *                              contains {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, Optional.empty(), Optional.empty());
    }

    /**
     * Creates a definition without work queues and work.
     *
     * @param type           the document type
     * @param codec          the codec of the current data version
     * @param currentVersion the data version the codec reads and writes
     * @param bootstrap      registers the schemas and fixes of the document type
     * @param initial        supplies the content of a new document
     * @param formats        the export formats in declaration order
     * @param progress       computes the progress, or {@code null} if the type reports none
     * @param displayName    the name users see for the type, empty if the module declares none
     * @param description    the one-line description of the type, empty if the module declares none
     * @throws NullPointerException if a component other than {@code progress} is {@code null} or {@code formats}
     *                              contains {@code null}
     */
    public DocumentDefinition(@NotNull final DocumentType<T> type,
                              @NotNull final Codec<T> codec,
                              @NotNull final DataVersion currentVersion,
                              @NotNull final DataFixerBootstrap bootstrap,
                              @NotNull final Supplier<? extends T> initial,
                              @NotNull final List<DocumentFormat<T>> formats,
                              @Nullable final Function<? super T, ? extends List<ProgressFacet>> progress,
                              @NotNull final Optional<LocalizedText> displayName,
                              @NotNull final Optional<LocalizedText> description) {
        this(type, codec, currentVersion, bootstrap, initial, formats, progress, displayName, description, List.of(),
                null);
    }

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code progress}, {@code work} and {@code languages} is
     *                              {@code null}, or {@code formats} or {@code queues} contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentDefinition {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(currentVersion, "currentVersion");
        Objects.requireNonNull(bootstrap, "bootstrap");
        Objects.requireNonNull(initial, "initial");
        formats = List.copyOf(Objects.requireNonNull(formats, "formats"));
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(description, "description");
        queues = List.copyOf(Objects.requireNonNull(queues, "queues"));
        Objects.requireNonNull(rules, "rules");
    }

    /**
     * Returns the checks of single documents the type declares.
     *
     * @return the checks in declaration order; empty if the type declares none
     * @see DocumentSpec#check(DocumentCheck)
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<DocumentCheck<T>> checks() {
        return this.rules.checks();
    }

    /**
     * Returns the export views the type declares.
     *
     * @return the views in declaration order; empty if the type declares none
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<ExportViewDefinition<T, ?>> exportViews() {
        return this.rules.exportViews();
    }

    /**
     * Returns the declaration of one export view of the type, in the reference's major.
     *
     * @param <V>  the view record
     * @param view the view
     * @return the declaration; empty if the type does not declare the view in that major
     * @throws NullPointerException if {@code view} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public <V extends Record> Optional<ExportViewDefinition<T, V>> exportView(@NotNull final ExportViewRef<?, V> view) {
        Objects.requireNonNull(view, "view");
        return this.rules.exportViews().stream().filter(declared -> declared.ref().equals(view)).findFirst()
                .map(declared -> (ExportViewDefinition<T, V>) declared);
    }

    /**
     * Tells whether a project holds at most one document of the type.
     *
     * @return {@code true} if the type declared {@link DocumentSpec#onePerProject()}
     * @since 0.1.0
     */
    public boolean onePerProject() {
        return this.rules.onePerProject();
    }

    /**
     * Tells whether other modules make documents of the type and name them after themselves.
     *
     * @return {@code true} if the type declared {@link DocumentSpec#namedAfterModules()}
     * @since 0.1.0
     */
    public boolean namedAfterModules() {
        return this.rules.namedAfterModules();
    }

    /**
     * Returns the keys that must be unique across the type's documents in a project.
     *
     * @return the keys in declaration order; empty if the type declares none
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<UniqueKey<T>> uniqueKeys() {
        return this.rules.uniqueKeys();
    }

    /**
     * Returns the rule every change of an existing document of the type must keep.
     *
     * <p>A guard declared as an {@link EditGuard} is returned as a {@link ProjectGuard} that asks it.
     *
     * @return the guard, or empty if the type declares none
     * @since 0.1.0
     * @see DocumentSpec#guard(EditGuard)
     * @see DocumentSpec#guard(ProjectGuard)
     */
    @NotNull
    public Optional<ProjectGuard<T>> guard() {
        return Optional.ofNullable(this.rules.guard());
    }

    /**
     * Returns the documents whose right to change governs places of documents of the type.
     *
     * @return the delegate, or empty if the type declares none
     * @since 0.1.0
     * @see DocumentSpec#writesGovernedBy(WriteDelegate)
     */
    @NotNull
    public Optional<WriteDelegate<T>> writeDelegate() {
        return Optional.ofNullable(this.rules.delegate());
    }

    /**
     * Returns the documents whose right to read decides which rows of documents of the type are seen.
     *
     * @return the visibility, or empty if every reader sees every row
     * @since 0.1.0
     * @see DocumentSpec#rowsVisible(RowVisibility)
     */
    @NotNull
    public Optional<RowVisibility<T>> rowVisibility() {
        return Optional.ofNullable(this.rules.visibility());
    }

    /**
     * Returns how documents of the type follow the documents their rows belong to through the trash and out of it.
     *
     * @return the follower, or empty if the type holds nothing for other documents
     * @since 0.1.0
     * @see DocumentSpec#followsOwners(OwnerFollower)
     */
    @NotNull
    public Optional<OwnerFollower<T>> ownerFollower() {
        return Optional.ofNullable(this.rules.follower());
    }

    /**
     * Returns how documents of the type follow the content of the documents their rows belong to.
     *
     * @return the follower, or empty if the type holds nothing that depends on the content of other documents
     * @since 0.1.0
     * @see DocumentSpec#followsContent(ContentFollower)
     */
    @NotNull
    public Optional<ContentFollower<T, ?>> contentFollower() {
        return Optional.ofNullable(this.rules.contentFollower());
    }

    /**
     * Returns what finds the references of documents of the type that no codec marks.
     *
     * @return the finder, or empty if the marked values are all the references there are
     * @since 0.1.0
     * @see DocumentSpec#findsReferences(ReferenceFinder)
     */
    @NotNull
    public Optional<ReferenceFinder> referenceFinder() {
        return Optional.ofNullable(this.rules.finder());
    }

    /**
     * Returns the references that keep a document of the type from being deleted without a word.
     *
     * @return the kinds, in declaration order; empty if nothing holds documents of the type
     * @since 0.1.0
     * @see DocumentSpec#heldBy(ReferenceKind...)
     */
    @NotNull
    @Unmodifiable
    public List<ReferenceKind> heldBy() {
        return this.rules.heldBy();
    }

    /**
     * Returns what lets a document of the type go on without others it is built on.
     *
     * @return the rule, or empty if the type declares none
     * @since 0.1.0
     * @see DocumentSpec#letsGo(LettingGo)
     */
    @NotNull
    public Optional<LettingGo<T>> lettingGo() {
        return Optional.ofNullable(this.rules.lettingGo());
    }

    /**
     * Returns where inside documents of the type comments may point.
     *
     * @return the anchor, or empty if comments are only about whole documents
     */
    @NotNull
    public Optional<CommentAnchor<?>> comments() {
        return Optional.ofNullable(this.commentAnchor);
    }

    /**
     * Tells whether documents of the type are stored in parts.
     *
     * @return {@code true} if the type declares {@link #parts()}
     */
    @Contract(pure = true)
    public boolean storedInParts() {
        return this.parts != null;
    }

    /**
     * Returns how documents of the type are stored in parts.
     *
     * @return the declaration
     * @throws IllegalStateException if the type is stored whole
     */
    @NotNull
    public DocumentParts<T, ?> requireParts() {
        if (this.parts == null) {
            throw new IllegalStateException("Document type " + this.type.id() + " is stored whole, not in parts");
        }
        return this.parts;
    }

    /**
     * Returns the export format with the given name.
     *
     * @param name the format name
     * @return the format, or empty if the document type has no format of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<DocumentFormat<T>> format(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.formats.stream().filter(format -> format.name().equals(name)).findFirst();
    }

    /**
     * Returns the content of a new document in a project without languages.
     *
     * @return a value from the declared supplier, or from the declared function of the project's languages called
     *         with {@link ProjectLanguages#none()}
     * @throws IllegalStateException if it returns {@code null}
     */
    @NotNull
    public T newContent() {
        final T content = this.initial.get();
        if (content == null) {
            throw new IllegalStateException("The initial content of " + this.type.id() + " is null");
        }
        return content;
    }

    /**
     * Returns the content of a new document in a project with the given languages.
     *
     * <p>A type that declared its initial content from the project's languages gets them here; any other type returns
     * what {@link #newContent()} returns. The result has not yet taken on the languages:
     * {@link #adoptLanguages(Object, ProjectLanguages)} does that.
     *
     * @param languages the project's languages, {@link ProjectLanguages#none()} if it has none
     * @return the initial content
     * @throws NullPointerException  if {@code languages} is {@code null}
     * @throws IllegalStateException if the declared function or supplier returns {@code null}
     */
    @NotNull
    public T newContent(@NotNull final ProjectLanguages languages) {
        Objects.requireNonNull(languages, "languages");
        if (this.initialFor == null) {
            return this.newContent();
        }
        final T content = this.initialFor.apply(languages);
        if (content == null) {
            throw new IllegalStateException("The initial content of " + this.type.id() + " is null");
        }
        return content;
    }

    /**
     * Tells whether the document type reports progress.
     *
     * @return {@code true} if the module declared a progress function
     */
    public boolean reportsProgress() {
        return this.progress != null;
    }

    /**
     * Returns the progress of a document's content, checked against the contract of
     * {@link DocumentSpec#progress(Function)}.
     *
     * <p>A module's tests call it to see the facets Parison stores for a document:
     * {@snippet lang=java id=checkProgress :
     * final List<ProgressFacet> progress = definition.document(QuestModule.LOG).orElseThrow()
     *         .progressOf(log);
     * }
     *
     * @param content the document content in the current data version
     * @return the facets in the order the module returned them, empty if the type reports no progress
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws IllegalStateException if the progress function returns {@code null}, a list containing {@code null}, or
     *                               two facets with the same kind and id; the message names the document type
     */
    @NotNull
    @Unmodifiable
    public List<ProgressFacet> progressOf(@NotNull final T content) {
        Objects.requireNonNull(content, "content");
        if (this.progress == null) {
            return List.of();
        }
        final List<ProgressFacet> facets = this.progress.apply(content);
        if (facets == null) {
            throw new IllegalStateException("The progress function of " + this.type.id() + " returned null; return "
                    + "an empty list to report nothing");
        }
        final List<ProgressFacet> copy = new ArrayList<>(facets.size());
        final Set<String> seen = new HashSet<>();
        for (final ProgressFacet facet : facets) {
            if (facet == null) {
                throw new IllegalStateException("The progress function of " + this.type.id() + " returned a list "
                        + "containing null");
            }
            if (!seen.add(facet.kind() + ":" + facet.id())) {
                throw new IllegalStateException("The progress function of " + this.type.id() + " returned the "
                        + facet.kind() + " facet " + facet.id() + " more than once");
            }
            copy.add(facet);
        }
        return List.copyOf(copy);
    }

    /**
     * Tells whether the document type declares how much of its work is open.
     *
     * @return {@code true} if the type declares a work function, or gets the default queues, whose counts come from
     *         its progress
     */
    public boolean reportsWork() {
        return this.work != null || this.usesDefaultQueues();
    }

    /**
     * Tells whether the document type gets the {@linkplain WorkQueue#defaults() default queues}: it reports progress
     * and declares no queue of its own.
     *
     * @return {@code true} if {@link #workQueues()} are the default queues
     */
    public boolean usesDefaultQueues() {
        return this.queues.isEmpty() && this.progress != null;
    }

    /**
     * Returns the work queues people see for documents of the type.
     *
     * @return the declared queues in declaration order; the default queues if the type reports progress and declares
     *         none; empty if the type has no work
     */
    @NotNull
    @Unmodifiable
    public List<WorkQueue> workQueues() {
        return this.usesDefaultQueues() ? WorkQueue.defaults() : this.queues;
    }

    /**
     * Returns the work queue of the given id.
     *
     * @param id the id of the queue
     * @return the queue among {@link #workQueues()}, or empty if there is none of that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<WorkQueue> queue(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.workQueues().stream().filter(queue -> queue.id().equals(id)).findFirst();
    }

    /**
     * Returns the open work of a document's content, checked against the contract of
     * {@link DocumentSpec#work(Function)}, and throws on the first count that breaks it.
     *
     * <p>A module's tests call it to see the counts Parison stores for a document:
     * {@snippet lang=java id=checkWork :
     * final List<WorkCount> work = definition.document(TilemapModule.MAP).orElseThrow()
     *         .workOf(map);
     * }
     *
     * @param content the document content in the current data version
     * @return the counts above 0 in the order the work function returned them; for default queues, one count per open
     *         state of each progress facet that has a breakdown, scoped to the facet; empty if the type has no work
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws IllegalStateException if the work function returns {@code null} or a list containing {@code null},
     *                               counts a queue the type does not declare, or counts one queue twice in one
     *                               scope; the message names the document type
     */
    @NotNull
    @Unmodifiable
    public List<WorkCount> workOf(@NotNull final T content) {
        return this.workOf(content, problem -> {
            throw new IllegalStateException(problem);
        });
    }

    /**
     * Returns the open work of a document's content, dropping every count that breaks the contract of
     * {@link DocumentSpec#work(Function)} and reporting it.
     *
     * <p>This is how Parison computes the work it stores when a document is saved: one broken count costs that count,
     * not the document's other work. A count is dropped when it names a queue the type does not declare, or when it
     * counts a queue in a scope that an earlier count of the same list already counted. Counts of 0 are left out
     * without a report, because they mean "nothing open". Whatever the work function throws, or for default queues
     * the progress function, propagates to the caller.
     *
     * @param content the document content in the current data version
     * @param dropped receives one sentence for each dropped count, naming the document type, the queue and how to
     *                fix it; called on the calling thread, before the method returns
     * @return the counts above 0 that keep the contract, in the order the work function returned them; for default
     *         queues, one count per open state of each progress facet that has a breakdown, scoped to the facet;
     *         empty if the type has no work
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the work function returns {@code null} or a list containing {@code null}; the
     *                               message names the document type
     */
    @NotNull
    @Unmodifiable
    public List<WorkCount> workOf(@NotNull final T content, @NotNull final Consumer<? super String> dropped) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(dropped, "dropped");
        final List<WorkCount> counts;
        if (this.work != null) {
            counts = this.work.apply(content);
            if (counts == null) {
                throw new IllegalStateException("The work function of " + this.type.id() + " returned null; return "
                        + "an empty list when nothing is open");
            }
        } else if (this.usesDefaultQueues()) {
            counts = defaultWork(this.progressOf(content));
        } else {
            return List.of();
        }
        final Set<String> declared = new HashSet<>();
        this.workQueues().forEach(queue -> declared.add(queue.id()));
        final Set<String> seen = new HashSet<>();
        final List<WorkCount> kept = new ArrayList<>(counts.size());
        for (final WorkCount count : counts) {
            if (count == null) {
                throw new IllegalStateException("The work function of " + this.type.id() + " returned a list "
                        + "containing null");
            }
            if (!declared.contains(count.queue())) {
                dropped.accept("The work function of " + this.type.id() + " counted the queue " + count.queue()
                        + ", which the document type does not declare; declare it with .queue(WorkQueue.of(\""
                        + count.queue() + "\", ...)) or remove the count");
                continue;
            }
            final String scope = count.scope().map(part -> part.kind() + " " + part.id()).orElse("");
            if (!seen.add(count.queue() + "\n" + scope)) {
                dropped.accept("The work function of " + this.type.id() + " counted the queue " + count.queue()
                        + (scope.isEmpty() ? " for the whole document" : " in the scope " + scope)
                        + " more than once; add the counts up into one");
                continue;
            }
            if (count.count() > 0) {
                kept.add(count);
            }
        }
        return List.copyOf(kept);
    }

    /**
     * Tells whether documents of the type work in the project's languages.
     *
     * @return {@code true} if the module declared
     *         {@link DocumentSpec#languages(Function, java.util.function.BiFunction)} for the type
     */
    public boolean worksInLanguages() {
        return this.languages != null;
    }

    /**
     * Returns the languages a document works in, checked against the contract of
     * {@link DocumentSpec#languages(Function, java.util.function.BiFunction)}.
     *
     * @param content the document content in the current data version
     * @return the languages in the order the module returned them, each once, compared without regard to case; empty
     *         if the type does not work in languages
     * @throws NullPointerException  if {@code content} is {@code null}
     * @throws IllegalStateException if the module returns {@code null}, a collection containing {@code null}, or a
     *                               tag that is not well-formed; the message names the document type
     */
    @NotNull
    @Unmodifiable
    public List<String> languagesOf(@NotNull final T content) {
        Objects.requireNonNull(content, "content");
        if (this.languages == null) {
            return List.of();
        }
        final Collection<String> read = this.languages.read().apply(content);
        if (read == null) {
            throw new IllegalStateException("The languages function of " + this.type.id() + " returned null; "
                    + "return an empty collection for a document without languages");
        }
        final Set<String> seen = new HashSet<>();
        final List<String> kept = new ArrayList<>(read.size());
        for (final String language : read) {
            if (language == null) {
                throw new IllegalStateException("The languages function of " + this.type.id() + " returned a "
                        + "collection containing null");
            }
            if (!ProgressFacet.isLanguageTag(language)) {
                throw new IllegalStateException("The languages function of " + this.type.id() + " returned \""
                        + language + "\", which is not a well-formed BCP 47 language tag");
            }
            if (seen.add(ProjectLanguages.key(language))) {
                kept.add(language);
            }
        }
        return List.copyOf(kept);
    }

    /**
     * Returns a document with the project's languages taken on, checked against the contract of
     * {@link DocumentSpec#languages(Function, java.util.function.BiFunction)}.
     *
     * <p>Parison calls it when a project's languages change and when a document is created; a module's tests call it
     * to see what Parison would store.
     *
     * @param content   the document content in the current data version
     * @param languages the project's languages
     * @return the content the module returned; {@code content} itself if the type does not work in languages
     * @throws NullPointerException  if an argument is {@code null}
     * @throws IllegalStateException if the module returns {@code null}, or content that lacks one of the project's
     *                               languages or one the document had before; the message names the document type
     *                               and the language
     */
    @NotNull
    public T adoptLanguages(@NotNull final T content, @NotNull final ProjectLanguages languages) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(languages, "languages");
        if (this.languages == null) {
            return content;
        }
        final List<String> before = this.languagesOf(content);
        final T adopted = this.languages.adopt().apply(content, languages);
        if (adopted == null) {
            throw new IllegalStateException("The language function of " + this.type.id() + " returned null; return "
                    + "the document, changed or not");
        }
        final List<String> after = this.languagesOf(adopted);
        final List<String> missing = languages.missingFrom(after);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("The language function of " + this.type.id() + " did not add the "
                    + "project's language " + missing.getFirst() + "; every document that works in languages takes "
                    + "on all of the project's languages");
        }
        final Set<String> kept = new HashSet<>();
        after.forEach(language -> kept.add(ProjectLanguages.key(language)));
        for (final String language : before) {
            if (!kept.contains(ProjectLanguages.key(language))) {
                throw new IllegalStateException("The language function of " + this.type.id() + " removed the "
                        + "language " + language + "; taking on the project's languages never removes one");
            }
        }
        return adopted;
    }

    /**
     * Derives the counts of the default queues from progress facets.
     *
     * @param facets the facets of one document, each kind and id once
     * @return one count per open state with items in each facet that has a breakdown, scoped to the facet, in facet
     *         order and then in the order of {@link ProgressState}
     */
    @NotNull
    private static List<WorkCount> defaultWork(@NotNull final List<ProgressFacet> facets) {
        final List<WorkCount> counts = new ArrayList<>();
        for (final ProgressFacet facet : facets) {
            final WorkScope scope = WorkScope.of(facet);
            for (final Map.Entry<ProgressState, Integer> entry : facet.breakdown().entrySet()) {
                if (entry.getKey() != ProgressState.DONE && entry.getValue() > 0) {
                    counts.add(WorkCount.of(WorkQueue.defaultId(entry.getKey()), scope, entry.getValue()));
                }
            }
        }
        return counts;
    }
}
