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


package de.splatgames.parison.module.api.check;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.service.Services;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What a check receives for one run: the project, its documents, the services of other modules, and where to report
 * what it finds.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A check runs for the project, not for a person: {@link #documents()} holds every stored document of the
 *       module's own types, whoever may read them. It holds none of another module, not even of one the module
 *       depends on; a check learns about those through {@link #services()}. What the problems list shows is narrowed
 *       to each reader later.</li>
 *   <li>Because the check sees more than a reader may, a problem's message never writes the name, or anything
 *       else, of a document other than the one the problem lies in: not of another character, a map, an object on
 *       it or a plan in another document. It writes a slot and adds a {@link Mention}, which the problems list fills
 *       for each reader with the words or with neutral ones such as "another archetype"; see
 *       {@link Problem#mentioning(Mention)}. The same holds for what {@link #services()} answers, since the
 *       services read as the project too.</li>
 *   <li>The documents show stored content only; pending suggestions are never part of them.</li>
 *   <li>Every problem reported in one run replaces the problems the same check reported in its previous run.</li>
 *   <li>The context is valid while the check runs and must not be kept beyond it.</li>
 * </ul>
 *
 * <p>Instances are confined to the check's thread. Parison implements the interface; a module's tests make one with
 * {@link #of(ProjectDocuments, Consumer)} or {@link #of(String, ProjectDocuments, Services, Extensions, Consumer)}
 * and collect what the check reports:
 *
 * <pre>{@code
 * List<Problem> problems = new ArrayList<>();
 * ShopCheck.check(shopkeeper, CheckContext.of(ProjectDocuments.of(documents), problems::add));
 * assertThat(problems).extracting(Problem::message).containsExactly("Mira sells nothing.");
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentCheck
 * @see ProjectCheck
 */
@ApiStatus.NonExtendable
public interface CheckContext {

    /**
     * The largest file {@link #file(String)} reads: 16 MiB.
     *
     * @since 0.1.0
     */
    int MAX_FILE_BYTES = 16 * 1024 * 1024;

    /**
     * Returns the id of the project the check runs in.
     *
     * @return the project id
     */
    @NotNull
    String project();

    /**
     * Returns the stored documents the check may read.
     *
     * @return the documents of the module's own types; a type of any other module has none here
     */
    @NotNull
    ProjectDocuments documents();

    /**
     * Returns the services of other modules, read as the project.
     *
     * @return the services
     */
    @NotNull
    Services services();

    /**
     * Returns the contributions of the modules enabled in the project, so a check can run what other modules
     * contribute to the module's own extension points.
     *
     * <p>A contribution that fails is reported against the module that contributed it and skipped; it never fails
     * the check that called it. A module that declares an extension point of checks runs them inside its own check:
     *
     * <pre>{@code
     * static void check(ProjectDocument<CharacterContent> character, CheckContext context) {
     *     for (Contributed<CharacterCheck> rule : context.extensions().of(NpcApi.CHECKS)) {
     *         rule.call(check -> {
     *             check.check(character, context);
     *             return Boolean.TRUE;
     *         });
     *     }
     * }
     * }</pre>
     *
     * @return the contributions; none outside a project, as in a context made for a test that gives none
     */
    @NotNull
    default Extensions extensions() {
        return Extensions.none();
    }

    /**
     * Reads a file of the project by its project path, such as the game's settings a check measures a document
     * against.
     *
     * <p>The path is resolved from the top of the project as {@link ProjectPaths#resolve(String, String)} resolves
     * it and compared by its {@link ProjectPaths#key(String) key}, so {@code ui/ui.json} and {@code UI/ui.json} read
     * the same file. The answer is the content of the file's current revision.
     *
     * <p>A check reads as the project, so the file is read only where every member of the project may see it: a
     * file in a folder whose viewing is restricted, or below one, is read as missing, and so is a file larger than
     * {@value #MAX_FILE_BYTES} bytes. Because a reader of the problems may still not know the file, a problem's
     * message never quotes the file's content; it may name the path the check asked for, which the check itself
     * fixes. A check that needs a file to run says nothing when the file is missing, or reports that once, on the
     * document it checks:
     *
     * <pre>{@code
     * Optional<byte[]> settings = context.file("ui/ui.json");
     * if (settings.isEmpty()) {
     *     return;
     * }
     * }</pre>
     *
     * <p>A problem found from a file is reported again when a document the check reads is stored; changing the file
     * alone does not run the check.
     *
     * @param path the project path, for example {@code ui/ui.json}
     * @return a copy of the file's bytes, or empty if the path names no file, the file may not be read or is too
     *         large, or the context reads no files, as one made for a test that gives none
     * @throws NullPointerException if {@code path} is {@code null}
     * @since 0.1.0
     */
    @NotNull
    default Optional<byte[]> file(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Optional.empty();
    }

    /**
     * Reports a problem the check found.
     *
     * @param problem the problem
     * @throws NullPointerException if {@code problem} is {@code null}
     */
    void report(@NotNull final Problem problem);

    /**
     * Returns a context over documents alone, for a module's tests: project id {@code "project"}, no services, no
     * contributions.
     *
     * @param documents the documents the check reads
     * @param reported  receives every problem the check reports, in order
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _ -> new")
    static CheckContext of(@NotNull final ProjectDocuments documents, @NotNull final Consumer<Problem> reported) {
        return of("project", documents, Services.none(), Extensions.none(), reported);
    }

    /**
     * Returns a context with everything a check may read, for a module's tests and for tools that run checks outside
     * Parison's problems list.
     *
     * @param project    the project id
     * @param documents  the documents the check reads
     * @param services   the services of other modules
     * @param extensions the contributions of the modules enabled in the project
     * @param reported   receives every problem the check reports, in order
     * @return the context
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    static CheckContext of(@NotNull final String project,
                           @NotNull final ProjectDocuments documents,
                           @NotNull final Services services,
                           @NotNull final Extensions extensions,
                           @NotNull final Consumer<Problem> reported) {
        return of(project, documents, services, extensions, Map.of(), reported);
    }

    /**
     * Returns a context with everything a check may read and the project's files, for a module's tests and for
     * tools that run checks outside Parison's problems list.
     *
     * <pre>{@code
     * CheckContext context = CheckContext.of("project", ProjectDocuments.of(documents), Services.none(),
     *         Extensions.none(), Map.of("ui/ui.json", settings), problems::add);
     * }</pre>
     *
     * @param project    the project id
     * @param documents  the documents the check reads
     * @param services   the services of other modules
     * @param extensions the contributions of the modules enabled in the project
     * @param files      the project's files by their project paths; {@link #file(String)} answers copies of them
     * @param reported   receives every problem the check reports, in order
     * @return the context
     * @throws NullPointerException     if an argument, a path or a file is {@code null}
     * @throws IllegalArgumentException if a path names nothing in the project, or two paths name the same file
     * @since 0.1.0
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    static CheckContext of(@NotNull final String project,
                           @NotNull final ProjectDocuments documents,
                           @NotNull final Services services,
                           @NotNull final Extensions extensions,
                           @NotNull final Map<String, byte[]> files,
                           @NotNull final Consumer<Problem> reported) {
        return new HeldCheckContext(project, documents, services, extensions, HeldCheckContext.files(files),
                reported);
    }
}
