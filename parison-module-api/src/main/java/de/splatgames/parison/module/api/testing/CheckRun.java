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

package de.splatgames.parison.module.api.testing;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.ProjectCheckDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.Services;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Runs a module's checks in a test, the way the problems list runs them: every check of a document type on every
 * fixture document of that type, then every check of the project once.
 *
 * <p>{@link ModuleTester#checks()} returns the run. The fixtures are the documents the checks read; the services,
 * contributions and files are those a {@link CheckContext} would offer in the project. The run fails with an
 * {@link AssertionError} where the server would fail or lose the result: when a check throws, and when a problem lies
 * in a document that is not one of the fixtures, which the problems list drops.
 * {@snippet lang=java :
 * final List<Problem> problems = ModuleTester.of(ShopsModule.class)
 *         .checks()
 *         .documents(mira, prices)
 *         .file("ui/ui.json", settings)
 *         .problems();
 * assertThat(problems).extracting(Problem::code).containsExactly("price-missing");
 * }
 *
 * <p>Instances are immutable; the checks run on the calling thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CheckRun {

    /**
     * The module and the modules its test reads.
     */
    @NotNull
    private final FixtureModules modules;

    /**
     * The module whose checks run.
     */
    @NotNull
    private final ModuleDefinition definition;

    /**
     * The fixture documents, in the order given.
     */
    @NotNull
    @Unmodifiable
    private final List<ProjectDocument<?>> documents;

    /**
     * The project id the context answers.
     */
    @NotNull
    private final String project;

    /**
     * The services the context offers.
     */
    @NotNull
    private final Services services;

    /**
     * The contributions the context offers.
     */
    @NotNull
    private final Extensions extensions;

    /**
     * The project's files by their paths, as given.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, byte[]> files;

    /**
     * Creates a run.
     *
     * @param modules    the module and the modules its test reads
     * @param definition the module
     * @param documents  the fixtures
     * @param project    the project id
     * @param services   the services
     * @param extensions the contributions
     * @param files      the files by their paths
     */
    private CheckRun(@NotNull final FixtureModules modules,
                     @NotNull final ModuleDefinition definition,
                     @NotNull @Unmodifiable final List<ProjectDocument<?>> documents,
                     @NotNull final String project,
                     @NotNull final Services services,
                     @NotNull final Extensions extensions,
                     @NotNull @Unmodifiable final Map<String, byte[]> files) {
        this.modules = modules;
        this.definition = definition;
        this.documents = documents;
        this.project = project;
        this.services = services;
        this.extensions = extensions;
        this.files = files;
    }

    /**
     * Returns a run of a module's checks with no fixtures, services, contributions or files, in the project
     * {@code test-project}.
     *
     * @param modules    the module and the modules its test reads
     * @param definition the module
     * @return the run
     */
    @NotNull
    static CheckRun of(@NotNull final FixtureModules modules, @NotNull final ModuleDefinition definition) {
        return new CheckRun(modules, definition, List.of(), "test-project", Services.none(), Extensions.none(),
                Map.of());
    }

    /**
     * Adds fixture documents, which the checks read and the document checks run on.
     *
     * @param documents the documents, of the module's types or of the types of modules its test reads
     * @return a run with the documents added after the ones it has
     * @throws NullPointerException if the array or a document is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public CheckRun documents(@NotNull final ProjectDocument<?>... documents) {
        final List<ProjectDocument<?>> more = new ArrayList<>(this.documents);
        for (final ProjectDocument<?> document : Objects.requireNonNull(documents, "documents")) {
            more.add(Objects.requireNonNull(document, "document"));
        }
        return new CheckRun(this.modules, this.definition, List.copyOf(more), this.project, this.services,
                this.extensions, this.files);
    }

    /**
     * Sets the project id the checks see.
     *
     * @param project the project id
     * @return a run in that project
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public CheckRun project(@NotNull final String project) {
        return new CheckRun(this.modules, this.definition, this.documents, Objects.requireNonNull(project, "project"),
                this.services, this.extensions, this.files);
    }

    /**
     * Sets the services of other modules the checks may call.
     *
     * @param services the services, for example from {@code Services.of(...)}
     * @return a run with those services
     * @throws NullPointerException if {@code services} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public CheckRun services(@NotNull final Services services) {
        return new CheckRun(this.modules, this.definition, this.documents, this.project,
                Objects.requireNonNull(services, "services"), this.extensions, this.files);
    }

    /**
     * Sets the contributions of other modules the checks run, for example the checks other modules contribute to
     * the module's extension point, made from
     * {@link de.splatgames.parison.module.api.extension.IntegrationOutcome#contributions()}.
     *
     * @param extensions the contributions
     * @return a run with those contributions
     * @throws NullPointerException if {@code extensions} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public CheckRun extensions(@NotNull final Extensions extensions) {
        return new CheckRun(this.modules, this.definition, this.documents, this.project, this.services,
                Objects.requireNonNull(extensions, "extensions"), this.files);
    }

    /**
     * Adds a file of the project, which {@link CheckContext#file(String)} reads.
     *
     * @param path  the project path, for example {@code ui/ui.json}
     * @param bytes the content; the run keeps a copy
     * @return a run with the file added, replacing one at the same path
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public CheckRun file(@NotNull final String path, @NotNull final byte[] bytes) {
        final Map<String, byte[]> more = new HashMap<>(this.files);
        more.put(Objects.requireNonNull(path, "path"), Objects.requireNonNull(bytes, "bytes").clone());
        return new CheckRun(this.modules, this.definition, this.documents, this.project, this.services,
                this.extensions, Map.copyOf(more));
    }

    /**
     * Runs the checks and returns what they report.
     *
     * @return the problems in the order reported: the document checks fixture by fixture in the order given, each
     *         type's checks in declaration order, then the project checks in declaration order
     * @throws AssertionError           if a fixture is of a type the module does not read, a check throws, or a
     *                                  problem lies in a document that is not a fixture
     * @throws IllegalArgumentException if a file's path names nothing in the project, or two paths name one file
     */
    @NotNull
    @Unmodifiable
    public List<Problem> problems() {
        final String what = "the checks of module " + this.definition.id();
        this.modules.requireReadable(this.documents, what);
        final List<Problem> found = new ArrayList<>();
        final CheckContext context = CheckContext.of(this.project, ProjectDocuments.of(this.documents),
                this.services, this.extensions, this.files, found::add);
        for (final ProjectDocument<?> fixture : this.documents) {
            for (final DocumentDefinition<?> type : this.definition.documents()) {
                if (type.type().equals(fixture.type())) {
                    run(type, fixture, context);
                }
            }
        }
        for (final ProjectCheckDefinition check : this.definition.checks()) {
            try {
                check.check().check(context);
            } catch (final RuntimeException | LinkageError thrown) {
                throw new AssertionError("The project check " + check.check() + " of module " + this.definition.id()
                        + " failed with " + thrown + "; the problems list keeps no result of a check that throws",
                        thrown);
            }
        }
        final Set<String> fixtures = new HashSet<>();
        this.documents.forEach(document -> fixtures.add(document.id()));
        for (final Problem problem : found) {
            if (!fixtures.contains(problem.place().document().id())) {
                throw new AssertionError("The problem " + problem.code() + " lies in the document "
                        + problem.place().document().id() + ", which is no fixture; the problems list drops a problem "
                        + "in a document the project does not hold");
            }
        }
        return List.copyOf(found);
    }

    /**
     * Runs the checks of one document type on a fixture of that type.
     *
     * @param <T>     the content type
     * @param type    the document type
     * @param fixture the fixture, of that type
     * @param context the context
     * @throws AssertionError if a check throws
     */
    @SuppressWarnings("unchecked")
    private static <T> void run(@NotNull final DocumentDefinition<T> type,
                                @NotNull final ProjectDocument<?> fixture,
                                @NotNull final CheckContext context) {
        final ProjectDocument<T> document = (ProjectDocument<T>) fixture;
        for (final DocumentCheck<T> check : type.checks()) {
            try {
                check.check(document, context);
            } catch (final RuntimeException | LinkageError thrown) {
                throw new AssertionError("The check " + check + " of " + type.type().id() + " failed on "
                        + fixture.id() + " with " + thrown + "; the problems list keeps no result of a check that "
                        + "throws", thrown);
            }
        }
    }

    /**
     * Describes the run by its module and fixtures.
     *
     * @return for example {@code CheckRun[core.shops, 2 documents]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CheckRun[" + this.definition.id() + ", " + this.documents.size() + " documents]";
    }
}
