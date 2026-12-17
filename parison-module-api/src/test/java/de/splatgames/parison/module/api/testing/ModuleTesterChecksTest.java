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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.assertj.core.groups.Tuple;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the run of a module's checks: what runs on which fixture, what the context offers, and where a run fails as
 * the problems list would.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterChecksTest {

    /**
     * The module's id.
     */
    static final ModuleId ID = ModuleId.of("test.checked");

    /**
     * The module's document type.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    @Test
    @DisplayName("runs every document check on each fixture of its type, then the project checks, in order")
    void runsChecksInOrder() {
        final ProjectDocument<Notes> first = notes("n1", "a", "");
        final ProjectDocument<Notes> second = notes("n2", "");

        final List<Problem> problems = ModuleTester.of(CheckedModule.class).checks()
                .documents(first, second).problems();

        assertThat(problems).extracting(Problem::code, problem -> problem.place().document().id())
                .containsExactly(
                        Tuple.tuple("blank-line", "n1"),
                        Tuple.tuple("blank-line", "n2"),
                        Tuple.tuple("count", "n1"));
        assertThat(problems.getLast().message()).isEqualTo("test-project has 2 notes");
    }

    @Test
    @DisplayName("hands the checks the project, services, contributions and files the run was given")
    void offersTheContext() {
        final byte[] limit = "1".getBytes(StandardCharsets.UTF_8);

        final CheckRun run = ModuleTester.of(CheckedModule.class).checks()
                .project("p7").services(Services.none()).extensions(Extensions.none())
                .file("Limits/notes.txt", limit)
                .documents(notes("n1", "a", "b"));
        limit[0] = '9';

        final List<Problem> problems = run.problems();

        assertThat(problems).extracting(Problem::code).containsExactly("too-long", "count");
        assertThat(problems.getLast().message()).isEqualTo("p7 has 1 notes");
        assertThat(run.documents(notes("n2", "c", "d")).problems()).extracting(Problem::code)
                .containsExactly("too-long", "too-long", "count");
    }

    @Test
    @DisplayName("fails where the problems list would lose the result: a check that throws, a problem elsewhere")
    void failsLikeTheServer() {
        assertThatThrownBy(() -> ModuleTester.of(CheckedModule.class).checks()
                .documents(notes("n1", "boom")).problems())
                .isInstanceOf(AssertionError.class).hasMessageContaining("failed on n1")
                .hasMessageContaining("boom");
        assertThatThrownBy(() -> ModuleTester.of(CheckedModule.class).checks()
                .documents(notes("n1", "elsewhere")).problems())
                .isInstanceOf(AssertionError.class).hasMessageContaining("which is no fixture");
        assertThatThrownBy(() -> ModuleTester.of(CheckedModule.class).checks()
                .documents(new ProjectDocument<>(ModuleTesterToolTest.NOTES, "x", "x", Notes.empty())).problems())
                .isInstanceOf(AssertionError.class).hasMessageContaining("does not declare");
        assertThat(ModuleTester.of(CheckedModule.class).checks().problems()).isEmpty();
    }

    /**
     * Makes a notes fixture.
     *
     * @param id    the document id
     * @param lines the lines
     * @return the fixture
     */
    @NotNull
    private static ProjectDocument<Notes> notes(@NotNull final String id, @NotNull final String... lines) {
        return new ProjectDocument<>(NOTES, id, id, new Notes(List.of(lines)));
    }

    /**
     * Reports blank lines and lines past the limit in {@code limits/notes.txt}; throws on a line {@code boom}, and
     * reports a line {@code elsewhere} in a document that does not exist.
     *
     * @param document the notes
     * @param context  the context
     */
    private static void checkLines(@NotNull final ProjectDocument<Notes> document,
                                   @NotNull final CheckContext context) {
        final Optional<Integer> limit = context.file("limits/notes.txt")
                .map(bytes -> Integer.parseInt(new String(bytes, StandardCharsets.UTF_8).strip()));
        final Place place = Place.of(document, DocumentPath.ROOT);
        for (final String line : document.content().lines()) {
            if ("boom".equals(line)) {
                throw new IllegalStateException("boom");
            }
            if ("elsewhere".equals(line)) {
                context.report(Problem.info("elsewhere", Place.of(DocumentRef.of("gone"), DocumentPath.ROOT), "x"));
            }
            if (line.isBlank()) {
                context.report(Problem.warning("blank-line", place, "A line is blank."));
            }
        }
        if (limit.isPresent() && document.content().lines().size() > limit.get()) {
            context.report(Problem.warning("too-long", place, "The notes are too long."));
        }
    }

    /**
     * A module with one checked document type and one project check.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class CheckedModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public CheckedModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Checked");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty)
                    .check(ModuleTesterChecksTest::checkLines);
            module.check(context -> {
                final List<ProjectDocument<Notes>> all = context.documents().documents(NOTES);
                if (!all.isEmpty()) {
                    context.report(Problem.info("count", Place.of(all.getFirst(), DocumentPath.ROOT),
                            context.project() + " has " + all.size() + " notes"));
                }
            });
        }
    }
}
