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

package de.splatgames.parison.module.api.internal;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.comment.CommentAnchor;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentLanguages;
import de.splatgames.parison.module.api.document.DocumentRules;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.EditGuard;
import de.splatgames.parison.module.api.document.write.LettingGo;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.document.write.WriteDelegate;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.view.ExportViewDefinition;
import de.splatgames.parison.module.api.format.view.ExportViewMapper;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Records the declaration of one document type and checks it afterwards.
 *
 * @param <T> the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DocumentRecorder<T> implements DocumentSpec<T> {

    /**
     * The document type.
     */
    @NotNull
    final DocumentType<T> type;

    /**
     * The module recorder, to reject calls after {@code define}.
     */
    @NotNull
    private final ModuleRecorder owner;

    /**
     * Every declared codec.
     */
    @NotNull
    private final List<Codec<T>> codecs = new ArrayList<>();

    /**
     * Every declared data version with its bootstrap.
     */
    @NotNull
    private final List<Map.Entry<DataVersion, DataFixerBootstrap>> data = new ArrayList<>();

    /**
     * Every declared initial-content supplier.
     */
    @NotNull
    private final List<Supplier<? extends T>> initials = new ArrayList<>();

    /**
     * Every declared initial-content function of the project's languages.
     */
    @NotNull
    private final List<Function<? super ProjectLanguages, ? extends T>> languageInitials = new ArrayList<>();

    /**
     * Every declared export format, in declaration order.
     */
    @NotNull
    private final List<DocumentFormat<T>> formats = new ArrayList<>();

    /**
     * Every declared display name and translation of it.
     */
    @NotNull
    private final Texts names = new Texts();

    /**
     * Every declared description and translation of it.
     */
    @NotNull
    private final Texts descriptions = new Texts();

    /**
     * The recorded icon names of the type.
     */
    @NotNull
    private final List<String> icons = new ArrayList<>();

    /**
     * Every declared progress function; more than one is a problem.
     */
    @NotNull
    private final List<Function<? super T, ? extends List<ProgressFacet>>> progresses = new ArrayList<>();

    /**
     * Every declared work queue, in declaration order.
     */
    @NotNull
    private final List<WorkQueue> queues = new ArrayList<>();

    /**
     * Every declared work function; more than one is a problem.
     */
    @NotNull
    private final List<Function<? super T, ? extends List<WorkCount>>> works = new ArrayList<>();

    /**
     * Every declared language support; more than one is a problem.
     */
    @NotNull
    private final List<DocumentLanguages<T>> languageSupports = new ArrayList<>();

    /**
     * Every declaration that the type is stored in parts; more than one is a problem.
     */
    @NotNull
    private final List<DocumentParts<T, ?>> partDeclarations = new ArrayList<>();

    /**
     * Every declared comment anchor; more than one is a problem.
     */
    @NotNull
    private final List<CommentAnchor<?>> commentAnchors = new ArrayList<>();

    /**
     * Every declared scope resolver, in declaration order.
     */
    @NotNull
    private final List<ScopeResolver> scopeResolvers = new ArrayList<>();

    /**
     * Whether agents change documents of the type only through the module's own tools.
     */
    private boolean onlyThroughTools;

    /**
     * Every declared document check, in declaration order.
     */
    @NotNull
    private final List<DocumentCheck<T>> checks = new ArrayList<>();

    /**
     * Every declared export view, in declaration order.
     */
    @NotNull
    private final List<ExportViewDefinition<T, ?>> exportViews = new ArrayList<>();

    /**
     * Whether a project holds at most one document of the type.
     */
    private boolean onePerProject;

    /**
     * Whether other modules make documents of the type and name them after themselves.
     */
    private boolean namedAfterModules;

    /**
     * Every declared unique key, in declaration order.
     */
    @NotNull
    private final List<UniqueKey<T>> uniqueKeys = new ArrayList<>();

    /**
     * Every declared edit guard, of either form, as a project guard; more than one is a problem.
     */
    @NotNull
    private final List<ProjectGuard<T>> guards = new ArrayList<>();

    /**
     * Every declared write delegate; more than one is a problem.
     */
    @NotNull
    private final List<WriteDelegate<T>> delegates = new ArrayList<>();

    /**
     * Every declared row visibility; more than one is a problem.
     */
    @NotNull
    private final List<RowVisibility<T>> visibilities = new ArrayList<>();

    /**
     * Every declared follower of owners; more than one is a problem.
     */
    @NotNull
    private final List<OwnerFollower<T>> followers = new ArrayList<>();

    /**
     * Every declared follower of content; more than one is a problem.
     */
    @NotNull
    private final List<ContentFollower<T, ?>> contentFollowers = new ArrayList<>();

    /**
     * Every declared finder of references; more than one is a problem.
     */
    @NotNull
    private final List<ReferenceFinder> finders = new ArrayList<>();

    /**
     * Every declared kind of reference that holds documents of the type.
     */
    @NotNull
    private final List<ReferenceKind> holders = new ArrayList<>();

    /**
     * Every declared rule of letting go; more than one is a problem.
     */
    @NotNull
    private final List<LettingGo<T>> lettingGo = new ArrayList<>();

    /**
     * Creates the recorder of a document type.
     *
     * @param type  the document type
     * @param owner the module recorder
     */
    DocumentRecorder(@NotNull final DocumentType<T> type, @NotNull final ModuleRecorder owner) {
        this.type = type;
        this.owner = owner;
    }

    /**
     * Records the display name.
     *
     * @param name the name
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> displayName(@NotNull final String name) {
        this.owner.ensureOpen();
        this.names.defaults.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Records a translation of the display name.
     *
     * @param languageTag the language tag
     * @param name        the translated name
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> displayName(@NotNull final String languageTag, @NotNull final String name) {
        this.owner.ensureOpen();
        this.names.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(name, "name")));
        return this;
    }

    /**
     * Records the description.
     *
     * @param description the description
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> description(@NotNull final String description) {
        this.owner.ensureOpen();
        this.descriptions.defaults.add(Objects.requireNonNull(description, "description"));
        return this;
    }

    /**
     * Records the icon name of the type.
     *
     * @param name the icon name
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> icon(@NotNull final String name) {
        this.owner.ensureOpen();
        this.icons.add(Objects.requireNonNull(name, "name"));
        return this;
    }

    /**
     * Checks the recorded icon of the type, which is optional.
     *
     * @param problems receives the problems
     * @return the icon name, or {@code null} if none is declared or the declaration has a problem
     */
    @Nullable
    String checkIcon(@NotNull final List<String> problems) {
        if (this.icons.isEmpty()) {
            return null;
        }
        if (this.icons.size() > 1) {
            problems.add("The icon of document type " + this.type.id() + " is declared " + this.icons.size()
                    + " times; declare it once");
            return null;
        }
        final String icon = this.icons.getFirst();
        if (icon.length() > ModuleDefinition.MAX_ICON_LENGTH || !ModuleDefinition.isValidIcon(icon)) {
            problems.add("The icon \"" + icon + "\" of document type " + this.type.id() + " is not an icon name; "
                    + "use the name of a Lucide icon of at most " + ModuleDefinition.MAX_ICON_LENGTH
                    + " lower-case letters and "
                    + "digits with single hyphens between words, for example document.icon(\"grid-3x3\")");
            return null;
        }
        return icon;
    }

    /**
     * Records a translation of the description.
     *
     * @param languageTag the language tag
     * @param description the translated description
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> description(@NotNull final String languageTag, @NotNull final String description) {
        this.owner.ensureOpen();
        this.descriptions.translations.add(Map.entry(Objects.requireNonNull(languageTag, "languageTag"),
                Objects.requireNonNull(description, "description")));
        return this;
    }

    /**
     * Records the codec.
     *
     * @param codec the codec
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> codec(@NotNull final Codec<T> codec) {
        this.owner.ensureOpen();
        this.codecs.add(Objects.requireNonNull(codec, "codec"));
        return this;
    }

    /**
     * Records the data version and bootstrap.
     *
     * @param current   the current data version
     * @param bootstrap the bootstrap
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> data(@NotNull final DataVersion current, @NotNull final DataFixerBootstrap bootstrap) {
        this.owner.ensureOpen();
        this.data.add(Map.entry(Objects.requireNonNull(current, "current"),
                Objects.requireNonNull(bootstrap, "bootstrap")));
        return this;
    }

    /**
     * Records the initial-content supplier.
     *
     * @param initial the supplier
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> initial(@NotNull final Supplier<? extends T> initial) {
        this.owner.ensureOpen();
        this.initials.add(Objects.requireNonNull(initial, "initial"));
        return this;
    }

    /**
     * Records the initial-content function of the project's languages.
     *
     * @param initial the function
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> initial(@NotNull final Function<? super ProjectLanguages, ? extends T> initial) {
        this.owner.ensureOpen();
        this.languageInitials.add(Objects.requireNonNull(initial, "initial"));
        return this;
    }

    /**
     * Records an export format.
     *
     * @param format the format
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> format(@NotNull final DocumentFormat<T> format) {
        this.owner.ensureOpen();
        this.formats.add(Objects.requireNonNull(format, "format"));
        return this;
    }

    /**
     * Records the progress function.
     *
     * @param progress the progress function
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> progress(@NotNull final Function<? super T, ? extends List<ProgressFacet>> progress) {
        this.owner.ensureOpen();
        this.progresses.add(Objects.requireNonNull(progress, "progress"));
        return this;
    }

    /**
     * Records a work queue.
     *
     * @param queue the queue
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> queue(@NotNull final WorkQueue queue) {
        this.owner.ensureOpen();
        this.queues.add(Objects.requireNonNull(queue, "queue"));
        return this;
    }

    /**
     * Records the work function.
     *
     * @param work the work function
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> work(@NotNull final Function<? super T, ? extends List<WorkCount>> work) {
        this.owner.ensureOpen();
        this.works.add(Objects.requireNonNull(work, "work"));
        return this;
    }

    /**
     * Records how documents of the type work in languages.
     *
     * @param read  returns the languages of a document
     * @param adopt takes on the project's languages
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> languages(@NotNull final Function<? super T, ? extends Collection<String>> read,
                                     @NotNull final BiFunction<? super T, ? super ProjectLanguages,
                                             ? extends T> adopt) {
        this.owner.ensureOpen();
        this.languageSupports.add(new DocumentLanguages<>(Objects.requireNonNull(read, "read"),
                Objects.requireNonNull(adopt, "adopt")));
        return this;
    }

    /**
     * Records that the type is stored in parts.
     *
     * @param parts the head codec, the kinds and how a value splits and assembles
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> parts(@NotNull final DocumentParts<T, ?> parts) {
        this.owner.ensureOpen();
        this.partDeclarations.add(Objects.requireNonNull(parts, "parts"));
        return this;
    }

    /**
     * Records the comment anchor.
     *
     * @param anchor the anchor
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> comments(@NotNull final CommentAnchor<?> anchor) {
        this.owner.ensureOpen();
        this.commentAnchors.add(Objects.requireNonNull(anchor, "anchor"));
        return this;
    }

    /**
     * Records the scope resolver.
     *
     * @param resolver the resolver
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> scopes(@NotNull final ScopeResolver resolver) {
        this.owner.ensureOpen();
        this.scopeResolvers.add(Objects.requireNonNull(resolver, "resolver"));
        return this;
    }

    /**
     * Records that agents change documents of the type only through the module's own tools.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> onlyThroughTools() {
        this.owner.ensureOpen();
        this.onlyThroughTools = true;
        return this;
    }

    /**
     * Records a document check.
     *
     * @param check the check
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> check(@NotNull final DocumentCheck<T> check) {
        this.owner.ensureOpen();
        this.checks.add(Objects.requireNonNull(check, "check"));
        return this;
    }

    /**
     * Records an export view in a version.
     *
     * @param <V>     the view record
     * @param view    the view
     * @param version the version
     * @param mapper  the mapper
     * @return this recorder
     * @throws IllegalArgumentException if the version is no version, outside the view's major or a pre-release
     */
    @NotNull
    @Override
    public <V extends Record> DocumentSpec<T> exportView(@NotNull final ExportViewRef<T, V> view,
                                                         @NotNull final String version,
                                                         @NotNull final ExportViewMapper<? super T, ? extends V>
                                                                 mapper) {
        this.owner.ensureOpen();
        this.exportViews.add(ExportViewDefinition.of(view, version, mapper));
        return this;
    }

    /**
     * Records that a project holds at most one document of the type.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> onePerProject() {
        this.owner.ensureOpen();
        this.onePerProject = true;
        return this;
    }

    /**
     * Records that other modules make documents of the type and name them after themselves.
     *
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> namedAfterModules() {
        this.owner.ensureOpen();
        this.namedAfterModules = true;
        return this;
    }

    /**
     * Records a unique key.
     *
     * @param name the key's name
     * @param keys returns the keys of a document
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> uniqueKeys(@NotNull final String name,
                                      @NotNull final Function<? super T, ? extends Collection<String>> keys) {
        this.owner.ensureOpen();
        this.uniqueKeys.add(new UniqueKey<>(Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(keys, "keys")));
        return this;
    }

    /**
     * Returns the unique keys recorded so far, for the module's check of the keys its types share.
     *
     * @return the keys, in the order declared
     */
    @NotNull
    @Unmodifiable
    List<UniqueKey<T>> recordedKeys() {
        return List.copyOf(this.uniqueKeys);
    }

    /**
     * Records a unique key shared with other types of the module.
     *
     * @param name       the key's name
     * @param keys       returns the keys of a document
     * @param sharedWith the other types that share the key
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> uniqueKeys(@NotNull final String name,
                                      @NotNull final Function<? super T, ? extends Collection<String>> keys,
                                      @NotNull final Set<? extends DocumentType<?>> sharedWith) {
        this.owner.ensureOpen();
        this.uniqueKeys.add(new UniqueKey<>(Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(keys, "keys"), Set.copyOf(Objects.requireNonNull(sharedWith, "sharedWith"))));
        return this;
    }

    /**
     * Records an edit guard.
     *
     * @param guard the guard
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> guard(@NotNull final EditGuard<T> guard) {
        this.owner.ensureOpen();
        this.guards.add(ProjectGuard.of(Objects.requireNonNull(guard, "guard")));
        return this;
    }

    /**
     * Records an edit guard that reads the project.
     *
     * @param guard the guard
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> guard(@NotNull final ProjectGuard<T> guard) {
        this.owner.ensureOpen();
        this.guards.add(Objects.requireNonNull(guard, "guard"));
        return this;
    }

    /**
     * Records a write delegate.
     *
     * @param delegate the delegate
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> writesGovernedBy(@NotNull final WriteDelegate<T> delegate) {
        this.owner.ensureOpen();
        this.delegates.add(Objects.requireNonNull(delegate, "delegate"));
        return this;
    }

    /**
     * Records a row visibility.
     *
     * @param visibility the visibility
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> rowsVisible(@NotNull final RowVisibility<T> visibility) {
        this.owner.ensureOpen();
        this.visibilities.add(Objects.requireNonNull(visibility, "visibility"));
        return this;
    }

    /**
     * Records a follower of owners.
     *
     * @param follower the follower
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> followsOwners(@NotNull final OwnerFollower<T> follower) {
        this.owner.ensureOpen();
        this.followers.add(Objects.requireNonNull(follower, "follower"));
        return this;
    }

    /**
     * Records a follower of content.
     *
     * @param follower the follower
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> followsContent(@NotNull final ContentFollower<T, ?> follower) {
        this.owner.ensureOpen();
        this.contentFollowers.add(Objects.requireNonNull(follower, "follower"));
        return this;
    }

    /**
     * Records a finder of references.
     *
     * @param finder the finder
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> findsReferences(@NotNull final ReferenceFinder finder) {
        this.owner.ensureOpen();
        this.finders.add(Objects.requireNonNull(finder, "finder"));
        return this;
    }

    /**
     * Records kinds of references that hold documents of the type.
     *
     * @param kinds the kinds
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> heldBy(@NotNull final ReferenceKind... kinds) {
        this.owner.ensureOpen();
        this.holders.addAll(List.of(Objects.requireNonNull(kinds, "kinds")));
        return this;
    }

    /**
     * Records a rule of letting go.
     *
     * @param rule the rule
     * @return this recorder
     */
    @NotNull
    @Override
    public DocumentSpec<T> letsGo(@NotNull final LettingGo<T> rule) {
        this.owner.ensureOpen();
        this.lettingGo.add(Objects.requireNonNull(rule, "rule"));
        return this;
    }

    /**
     * Checks the declared export views and unique keys: each view of this type and each name once.
     *
     * @param problems receives the problems
     */
    private void checkRules(@NotNull final List<String> problems) {
        final Set<String> views = new HashSet<>();
        for (final ExportViewDefinition<T, ?> view : this.exportViews) {
            if (!view.ref().type().equals(this.type)) {
                problems.add("Document type " + this.type.id() + " declares the export view " + view.ref().id()
                        + " of another document type; declare a view on the type it belongs to");
            }
            if (!views.add(view.ref().name())) {
                problems.add("Document type " + this.type.id() + " declares the export view " + view.ref().name()
                        + " more than once; declare each view once");
            }
        }
        once(problems, "an edit guard", this.guards.size());
        once(problems, "a write delegate", this.delegates.size());
        once(problems, "its row visibility", this.visibilities.size());
        once(problems, "a follower of owners", this.followers.size());
        once(problems, "a follower of content", this.contentFollowers.size());
        once(problems, "a finder of references", this.finders.size());
        once(problems, "how it lets go", this.lettingGo.size());
        if (new HashSet<>(this.holders).size() != this.holders.size()) {
            problems.add("Document type " + this.type.id() + " declares more than once that a kind of reference holds "
                    + "it; declare each kind once");
        }
        final Set<String> keys = new HashSet<>();
        for (final UniqueKey<T> key : this.uniqueKeys) {
            if (!keys.add(key.name())) {
                problems.add("Document type " + this.type.id() + " declares the unique key " + key.name()
                        + " more than once; declare each key once");
            }
            for (final DocumentType<?> other : key.sharedWith()) {
                if (other.equals(this.type)) {
                    problems.add("Document type " + this.type.id() + " shares the unique key " + key.name()
                            + " with itself; name only the other types that share it");
                } else if (!other.module().equals(this.type.module())) {
                    problems.add("Document type " + this.type.id() + " shares the unique key " + key.name()
                            + " with " + other.id() + " of another module; share keys only within the module");
                }
            }
        }
    }

    /**
     * Reports a rule declared more than once.
     *
     * @param problems receives the problem
     * @param what     the rule, for the message
     * @param count    how often it was declared
     */
    private void once(@NotNull final List<String> problems, @NotNull final String what, final int count) {
        if (count > 1) {
            problems.add("Document type " + this.type.id() + " declares " + what + " " + count + " times; declare "
                    + "it once");
        }
    }

    /**
     * Checks the recorded comment anchor.
     *
     * @param payloadIds the ids of the payload types the module declares
     * @param problems   receives the problems
     * @return the anchor, or {@code null} if the type declares none or the declaration has problems
     */
    @Nullable
    private CommentAnchor<?> commentAnchor(@NotNull final Set<String> payloadIds,
                                           @NotNull final List<String> problems) {
        if (this.commentAnchors.isEmpty()) {
            return null;
        }
        final String id = this.type.id();
        if (this.commentAnchors.size() > 1) {
            problems.add("Document type " + id + " declares its comment anchor " + this.commentAnchors.size()
                    + " times; declare it once");
            return null;
        }
        final CommentAnchor<?> anchor = this.commentAnchors.getFirst();
        if (!payloadIds.contains(anchor.type().id())) {
            problems.add("The comment anchor of document type " + id + " is the payload type "
                    + anchor.type().id() + ", which the module does not declare; declare it with "
                    + "module.payload(" + anchor.type().id() + ", version, bootstrap)");
            return null;
        }
        return anchor;
    }

    /**
     * Checks the recorded work queues and work function.
     *
     * @param activityIds the ids of every activity the module declares
     * @param problems    receives the problems
     */
    private void checkWork(@NotNull final Set<String> activityIds, @NotNull final List<String> problems) {
        final String id = this.type.id();
        final Set<String> seen = new LinkedHashSet<>();
        for (final WorkQueue queue : this.queues) {
            if (!ModuleRecorder.isValidLocalId(queue.id())) {
                problems.add("The work queue id \"" + queue.id() + "\" of document type " + id + " is invalid; "
                        + "use 1 to " + DocumentType.MAX_NAME_LENGTH + " lower-case letters a-z, digits and "
                        + "single inner hyphens, starting with a letter, for example \"unplaced-spawns\"");
            } else if (!seen.add(queue.id())) {
                problems.add("Document type " + id + " declares the work queue " + queue.id() + " more than "
                        + "once; declare each queue once");
            }
            if (queue.state() == ProgressState.DONE) {
                problems.add("The work queue " + queue.id() + " of document type " + id + " has the state DONE, "
                        + "which is not open work; use MISSING, IN_PROGRESS, ATTENTION or PROBLEM");
            }
            if (queue.exclusive() && queue.activities().isEmpty()) {
                problems.add("The work queue " + queue.id() + " of document type " + id + " is exclusive to "
                        + "its activities but serves none; name them with .forActivities(...), or drop "
                        + ".exclusiveToActivities() so everybody sees it");
            }
            for (final String activity : queue.activities()) {
                if (!activityIds.contains(activity)) {
                    problems.add("The work queue " + queue.id() + " of document type " + id + " serves the "
                            + "activity " + activity + ", which the module does not declare; declare it with "
                            + "module.activity(\"" + activity + "\")");
                }
            }
        }
        if (this.works.size() > 1) {
            problems.add("Document type " + id + " declares its work " + this.works.size() + " times; declare "
                    + "it once");
        }
        if (!this.works.isEmpty() && this.queues.isEmpty()) {
            problems.add("Document type " + id + " declares its work but no work queue; declare the queues it "
                    + "counts with .queue(WorkQueue.of(...))");
        }
        if (this.works.isEmpty() && !this.queues.isEmpty()) {
            problems.add("Document type " + id + " declares work queues but no work function to count them; "
                    + "declare it with .work(...)");
        }
    }

    /**
     * Checks the recorded declaration.
     *
     * @param activityIds the ids of every activity the module declares, for the queues
     * @param payloadIds  the ids of every payload type the module declares, for the comment anchor
     * @param problems    receives the problems
     * @return the definition, or {@code null} if the declaration has problems
     */
    @Nullable
    DocumentDefinition<T> check(@NotNull final Set<String> activityIds,
                                @NotNull final Set<String> payloadIds,
                                @NotNull final List<String> problems) {
        final int before = problems.size();
        final String id = this.type.id();
        final CommentAnchor<?> anchor = this.commentAnchor(payloadIds, problems);
        final DocumentParts<T, ?> parts = this.parts(problems);
        final Codec<T> codec = parts != null ? parts.wholeCodec()
                : this.partDeclarations.isEmpty() ? this.codec(problems) : null;
        Map.Entry<DataVersion, DataFixerBootstrap> declared = null;
        if (this.data.isEmpty()) {
            problems.add("Document type " + id + " declares no data version; declare it with "
                    + ".data(new DataVersion(1), bootstrap), the bootstrap registering a schema for version 1");
        } else if (this.data.size() > 1) {
            problems.add("Document type " + id + " declares its data " + this.data.size() + " times; declare "
                    + "it once");
        } else {
            declared = this.data.getFirst();
            final List<TypeReference> references = new ArrayList<>(List.of(this.type.typeReference()));
            if (parts != null) {
                for (final PartKind<?> kind : parts.kinds()) {
                    references.add(kind.typeReference(this.type));
                }
            }
            checkData("document type", references, declared.getKey(), declared.getValue(), problems);
        }
        Supplier<? extends T> initial = null;
        Function<? super ProjectLanguages, ? extends T> languageInitial = null;
        final int initialCount = this.initials.size() + this.languageInitials.size();
        if (initialCount == 0) {
            problems.add("Document type " + id + " declares no initial content; declare it with "
                    + ".initial(...)");
        } else if (initialCount > 1) {
            problems.add("Document type " + id + " declares its initial content " + initialCount
                    + " times; declare it once");
        } else if (this.languageInitials.isEmpty()) {
            initial = this.initials.getFirst();
        } else {
            languageInitial = this.languageInitials.getFirst();
            final Function<? super ProjectLanguages, ? extends T> function = languageInitial;
            initial = () -> function.apply(ProjectLanguages.none());
        }
        if (this.progresses.size() > 1) {
            problems.add("Document type " + id + " declares its progress " + this.progresses.size()
                    + " times; declare it once");
        }
        this.checkWork(activityIds, problems);
        final LocalizedText displayName = this.names.isEmpty() ? null
                : ModuleRecorder.checkedText(this.names, "the display name of document type " + id,
                        ModuleDefinition.MAX_DISPLAY_NAME_LENGTH, "document.displayName(\"Example\")", false, problems);
        final LocalizedText description = this.descriptions.isEmpty() ? null
                : ModuleRecorder.checkedText(this.descriptions, "the description of document type " + id,
                        LocalizedText.MAX_LENGTH, "document.description(\"What the document holds\")", false,
                        problems);
        final Map<String, Boolean> formatNames = new LinkedHashMap<>();
        for (final DocumentFormat<T> format : this.formats) {
            final String formatName = format.name();
            final String nameProblem = formatNameProblem(formatName, id);
            if (nameProblem != null) {
                problems.add(nameProblem);
            } else if (formatNames.put(formatName, Boolean.TRUE) != null) {
                problems.add("Document type " + id + " declares the format " + formatName + " more than once");
            }
            formatDetailProblems(format, formatName, id, problems);
        }
        if (this.languageSupports.size() > 1) {
            problems.add("Document type " + id + " declares its languages " + this.languageSupports.size()
                    + " times; declare them once");
        }
        if (this.scopeResolvers.size() > 1) {
            problems.add("Document type " + id + " declares its scopes " + this.scopeResolvers.size()
                    + " times; declare one resolver that reports every scope");
        }
        this.checkRules(problems);
        if (problems.size() > before || codec == null || declared == null || initial == null) {
            return null;
        }
        return new DocumentDefinition<>(this.type, codec, declared.getKey(), declared.getValue(), initial,
                this.formats, this.progresses.isEmpty() ? null : this.progresses.getFirst(),
                Optional.ofNullable(displayName), Optional.ofNullable(description), this.queues,
                this.works.isEmpty() ? null : this.works.getFirst(),
                this.languageSupports.isEmpty() ? null : this.languageSupports.getFirst(), languageInitial, parts,
                anchor, this.scopeResolvers.isEmpty() ? null : this.scopeResolvers.getFirst(),
                this.onlyThroughTools, new DocumentRules<>(this.checks, this.exportViews, this.onePerProject,
                this.uniqueKeys, this.guards.isEmpty() ? null : this.guards.getFirst(),
                this.delegates.isEmpty() ? null : this.delegates.getFirst(),
                this.visibilities.isEmpty() ? null : this.visibilities.getFirst(),
                this.followers.isEmpty() ? null : this.followers.getFirst(),
                this.contentFollowers.isEmpty() ? null : this.contentFollowers.getFirst(),
                this.finders.isEmpty() ? null : this.finders.getFirst(), this.holders,
                this.lettingGo.isEmpty() ? null : this.lettingGo.getFirst(), this.namedAfterModules));
    }

    /**
     * Checks the declaration that the type is stored in parts.
     *
     * <p>A type stored in parts has its codec from the declaration and computes no progress, work or languages,
     * since each of them needs the whole document on every save.
     *
     * @param problems receives the problems
     * @return the declaration, or {@code null} if the type is stored whole or the declaration has problems
     */
    @Nullable
    private DocumentParts<T, ?> parts(@NotNull final List<String> problems) {
        if (this.partDeclarations.isEmpty()) {
            return null;
        }
        final String id = this.type.id();
        final int before = problems.size();
        if (this.partDeclarations.size() > 1) {
            problems.add("Document type " + id + " declares its parts " + this.partDeclarations.size()
                    + " times; declare them once");
        }
        final DocumentParts<T, ?> parts = this.partDeclarations.getFirst();
        if (parts.kinds().isEmpty()) {
            problems.add("Document type " + id + " is stored in parts but adds no part kind; add one with "
                    + ".withKind(PartKind.of(\"name\", Type.class))");
        }
        if (!this.codecs.isEmpty()) {
            problems.add("Document type " + id + " is stored in parts and declares a codec; leave the codec out, "
                    + "the head codec and the part kinds encode the document");
        }
        if (!this.progresses.isEmpty() || !this.works.isEmpty() || !this.queues.isEmpty()) {
            problems.add("Document type " + id + " is stored in parts and declares progress or work, which would "
                    + "need the whole document on every save; leave them out");
        }
        if (!this.languageSupports.isEmpty()) {
            problems.add("Document type " + id + " is stored in parts and declares languages, which would need "
                    + "the whole document on every save; leave them out");
        }
        if (!this.guards.isEmpty() || !this.delegates.isEmpty() || !this.visibilities.isEmpty()
                || !this.followers.isEmpty() || !this.contentFollowers.isEmpty() || !this.lettingGo.isEmpty()) {
            problems.add("Document type " + id + " is stored in parts and declares an edit guard, a write delegate, "
                    + "its row visibility, a follower of owners or of content, or how it lets go, which apply to "
                    + "documents stored whole; leave them out");
        }
        return problems.size() > before ? null : parts;
    }

    /**
     * Checks a format's shape and file recognition: a recognition needs a readable format and the kind that fits
     * the shape.
     *
     * @param format     the format
     * @param formatName its name, for the messages
     * @param id         the document type id, for the messages
     * @param problems   receives the problems
     */
    private static void checkRecognition(@NotNull final DocumentFormat<?> format,
                                         @NotNull final String formatName,
                                         @NotNull final String id,
                                         @NotNull final List<String> problems) {
        final ExportShape shape = format.shape();
        final Optional<FileRecognition> recognition = format.recognition();
        if (shape == null || recognition == null) {
            problems.add("Format " + formatName + " of document type " + id + " returns null from "
                    + (shape == null ? "shape()" : "recognition()") + "; return a value");
            return;
        }
        if (recognition.isEmpty()) {
            return;
        }
        if (!format.canRead()) {
            problems.add("Format " + formatName + " of document type " + id + " recognizes files but cannot read "
                    + "them; return true from canRead() and implement read, or return no recognition");
        }
        if (recognition.get().isDirectory() && shape.isFile()) {
            problems.add("Format " + formatName + " of document type " + id + " writes one file but recognizes "
                    + "directories; use FileRecognition.extensions(...) for a one-file format");
        } else if (!recognition.get().isDirectory() && !shape.isFile()) {
            problems.add("Format " + formatName + " of document type " + id + " writes a directory but "
                    + "recognizes single files; declare shape() ExportShape.file(...) if it always writes one "
                    + "file, or use FileRecognition.directoryOf(...)");
        }
    }

    /**
     * Returns the declared codec, or derives it from a public record.
     *
     * @param problems receives the problems
     * @return the codec, or {@code null} if there is none and none can be derived
     */
    @Nullable
    private Codec<T> codec(@NotNull final List<String> problems) {
        final String id = this.type.id();
        if (this.codecs.size() > 1) {
            problems.add("Document type " + id + " declares " + this.codecs.size() + " codecs; declare one");
            return null;
        }
        if (this.codecs.size() == 1) {
            return this.codecs.getFirst();
        }
        final Class<T> valueType = this.type.valueType();
        if (!valueType.isRecord() || !Modifier.isPublic(valueType.getModifiers())) {
            problems.add("Document type " + id + " declares no codec, and its value type "
                    + valueType.getName() + " is not a public record a codec could be derived from; declare "
                    + "one with .codec(...)");
            return null;
        }
        try {
            return derive(valueType);
        } catch (final IllegalArgumentException exception) {
            problems.add("Document type " + id + ": " + exception.getMessage());
            return null;
        }
    }

    /**
     * Derives the codec of a record value type.
     *
     * @param <R>       the record type
     * @param valueType the value type, checked to be a record
     * @return the derived codec
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <R> Codec<R> derive(@NotNull final Class<R> valueType) {
        return (Codec<R>) RecordCodecs.derive((Class) valueType);
    }

    /**
     * Checks the data version and runs the bootstrap against recording registries.
     *
     * @param kind       what the data belongs to in messages, {@code document type} or {@code payload type}
     * @param references the type references fixes may be registered under: the type's own first, whose id
     *                   names the type in messages, then those of the part kinds of a type stored in parts
     * @param current    the declared current version
     * @param bootstrap  the declared bootstrap
     * @param problems   receives the problems
     */
    public static void checkData(@NotNull final String kind,
                                 @NotNull final List<TypeReference> references,
                                 @NotNull final DataVersion current,
                                 @NotNull final DataFixerBootstrap bootstrap,
                                 @NotNull final List<String> problems) {
        final String id = references.getFirst().getId();
        final String of = kind + " " + id;
        if (current.getVersion() <= 0) {
            problems.add(Character.toUpperCase(of.charAt(0)) + of.substring(1) + " declares data version "
                    + current.getVersion() + "; data versions start at 1");
            return;
        }
        final RecordingSchemas schemas = new RecordingSchemas();
        final RecordingFixes fixes = new RecordingFixes();
        try {
            bootstrap.registerSchemas(schemas);
            bootstrap.registerFixes(fixes);
        } catch (final RuntimeException exception) {
            problems.add("The bootstrap of " + of + " failed: " + exception);
            return;
        }
        if (schemas.get(current) == null) {
            problems.add("The bootstrap of " + of + " registers no schema for its current data version "
                    + current.getVersion() + "; registered are " + schemas.versionList());
        }
        for (final DataVersion registered : schemas.versions()) {
            if (registered.compareTo(current) > 0) {
                problems.add("The bootstrap of " + of + " registers a schema for version "
                        + registered.getVersion() + ", above the current data version " + current.getVersion());
            }
        }
        for (int index = 0; index < fixes.fixes.size(); index++) {
            final DataFix<?> fix = fixes.fixes.get(index);
            final TypeReference registeredUnder = fixes.types.get(index);
            if (!references.contains(registeredUnder)) {
                problems.add("The fix " + fix.name() + " of " + of + " is registered under "
                        + registeredUnder.getId() + "; register it under the " + kind + "'s typeReference()"
                        + (references.size() > 1 ? " or a part kind's typeReference(type)" : ""));
            }
            if (fix.toVersion().compareTo(current) > 0) {
                problems.add("The fix " + fix.name() + " of " + of + " leads to version "
                        + fix.toVersion().getVersion() + ", above the current data version "
                        + current.getVersion());
            }
        }
    }

    /**
     * Checks the name of a format, for a document type's own formats and for
     * {@link ModuleDefinition#formatProblems(DocumentFormat, DocumentType)}.
     *
     * @param name the name
     * @param id   the document type id, for the message
     * @return the problem, or {@code null} if the name is valid
     */
    @Nullable
    public static String formatNameProblem(@Nullable final String name, @NotNull final String id) {
        if (name == null || !IdSyntax.isValidSegment(name) || name.length() > DocumentType.MAX_NAME_LENGTH) {
            return "Format \"" + name + "\" of document type " + id + " has an invalid name; use lower-case letters "
                    + "a-z, digits and single inner hyphens, starting with a letter";
        }
        return null;
    }

    /**
     * Checks everything of a format but its name: its display name, its description, their translations, and its
     * shape and recognition.
     *
     * @param format     the format
     * @param formatName its name, for the messages
     * @param id         the document type id, for the messages
     * @param problems   receives the problems
     */
    public static void formatDetailProblems(@NotNull final DocumentFormat<?> format,
                                            @Nullable final String formatName,
                                            @NotNull final String id,
                                            @NotNull final List<String> problems) {
        final String declared = format.displayName();
        final String displayName = declared == null ? "" : declared;
        if (displayName.isBlank()) {
            problems.add("Format " + formatName + " of document type " + id + " has a blank display name");
        } else {
            ModuleRecorder.checkText("the display name of format " + formatName + " of document type " + id,
                    displayName, ModuleDefinition.MAX_DISPLAY_NAME_LENGTH, problems);
        }
        final Texts formatTexts = new Texts();
        formatTexts.defaults.add(displayName);
        formatTexts.translations.addAll(format.displayNameTranslations().entrySet());
        ModuleRecorder.checkTranslations(formatTexts,
                "the display name of format " + formatName + " of document type " + id,
                ModuleDefinition.MAX_DISPLAY_NAME_LENGTH, problems);
        final Texts formatDescriptions = new Texts();
        format.description().ifPresent(formatDescriptions.defaults::add);
        formatDescriptions.translations.addAll(format.descriptionTranslations().entrySet());
        if (!formatDescriptions.isEmpty()) {
            final String what = "the description of format " + formatName + " of document type " + id;
            formatDescriptions.defaults.forEach(text -> ModuleRecorder.checkText(what, text, LocalizedText.MAX_LENGTH,
                    problems));
            ModuleRecorder.checkTranslations(formatDescriptions, what, LocalizedText.MAX_LENGTH, problems);
        }
        checkRecognition(format, String.valueOf(formatName), id, problems);
    }
}
