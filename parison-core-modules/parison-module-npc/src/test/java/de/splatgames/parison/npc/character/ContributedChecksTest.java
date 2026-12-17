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

package de.splatgames.parison.npc.character;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.ContributionFailure;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.extension.CharacterCheck;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that characters and archetypes run the checks other modules contribute: each contribution reports into the
 * document's check, a failing one is reported against its module and skipped, and none run without contributions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedChecksTest {

    /**
     * The module under test.
     */
    private static final ModuleDefinition DEFINITION = ModuleTester.of(NpcModule.class).definition();

    /**
     * A contributing module.
     */
    private static final ModuleId ENGINE = ModuleId.of("acme.engine");

    /**
     * A second contributing module, whose check throws.
     */
    private static final ModuleId BROKEN = ModuleId.of("acme.broken");

    /**
     * Creates the test class.
     */
    ContributedChecksTest() {
    }

    /**
     * Declares the extension point and runs the contributions on both document types.
     */
    @Test
    @DisplayName("the module offers the checks point and both types run its contributions")
    void declared() {
        assertThat(DEFINITION.extensionPoints()).contains(NpcApi.CHECKS);
        for (final DocumentType<CharacterContent> type : List.of(NpcApi.CHARACTER, NpcApi.ARCHETYPE)) {
            assertThat(DEFINITION.document(type).orElseThrow().checks()).hasAtLeastOneElementOfType(
                    ContributedChecks.class);
        }
    }

    /**
     * Runs every contribution with the document and the context, and keeps going past one that throws, which is
     * reported against its module.
     */
    @Test
    @DisplayName("each contribution reports on the document; a failing one is blamed on its module and skipped")
    void runsEveryContribution() {
        final List<ContributionFailure> failures = new ArrayList<>();
        final CharacterCheck named = (document, context) -> context.report(Problem.warning("engine-name",
                Place.of(DocumentRef.of(document.id())), "The engine wants a shorter name for " + document.id()));
        final CharacterCheck broken = (document, context) -> {
            throw new IllegalStateException("broken on purpose");
        };
        final Context context = new Context(Extensions.from(List.of(
                Contributed.of(NpcApi.CHECKS, BROKEN, broken).reportingTo(failures::add),
                Contributed.of(NpcApi.CHECKS, ENGINE, named).reportingTo(failures::add))), new ArrayList<>());

        new ContributedChecks().check(mira(), context);

        assertThat(context.problems()).extracting(Problem::code, Problem::message)
                .containsExactly(tuple("engine-name",
                        "The engine wants a shorter name for mira"));
        assertThat(failures).extracting(ContributionFailure::contributor).containsExactly(BROKEN);
    }

    /**
     * Runs nothing where the context gives no contributions.
     */
    @Test
    @DisplayName("without contributions nothing is reported")
    void nothingWithoutContributions() {
        final Context context = new Context(Extensions.none(), new ArrayList<>());

        new ContributedChecks().check(mira(), context);

        assertThat(context.problems()).isEmpty();
    }

    /**
     * Returns a character with nothing but a key.
     *
     * @return the character
     */
    @NotNull
    private static ProjectDocument<CharacterContent> mira() {
        return new ProjectDocument<>(NpcApi.CHARACTER, "mira", "Mira", new CharacterContent("mira", List.of(),
                Optional.empty(), CharacterValues.INHERIT_ALL, List.of(), Map.of(), OptionalInt.empty()));
    }

    /**
     * A check context with fixed contributions that keeps what is reported.
     *
     * @param extensions the contributions
     * @param problems   what was reported
     */
    private record Context(@NotNull Extensions extensions, @NotNull List<Problem> problems) implements CheckContext {

        /**
         * Returns the project.
         *
         * @return a fixed project id
         */
        @NotNull
        @Override
        public String project() {
            return "project";
        }

        /**
         * Returns no documents.
         *
         * @return no documents
         */
        @NotNull
        @Override
        public ProjectDocuments documents() {
            return ProjectDocuments.of(List.of());
        }

        /**
         * Returns no services.
         *
         * @return no services
         */
        @NotNull
        @Override
        public Services services() {
            return Services.none();
        }

        /**
         * Keeps a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }
}
