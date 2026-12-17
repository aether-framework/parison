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

package de.splatgames.parison.translation.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ScopeRun;
import de.splatgames.parison.translation.Fixtures;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.agent.TranslationAgents;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the language scope of translation tables: every stored value resolves to a language or to the scope as a
 * whole, a text resolves to exactly its own language, and the values a project offers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LanguageScopeTest {

    /**
     * The module's resolver for tables, as the test kit runs it.
     */
    @NotNull
    private static final ScopeRun<TranslationTable> RESOLVER =
            ModuleTester.of(TranslationModule.class).scopes(TranslationModule.TABLE);

    /**
     * Returns the seeds of the property test.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(40, LongStream.range(1, 401).toArray());
    }

    @Test
    @DisplayName("the module declares the language scope, and tables report what their changes touch")
    void declaresTheScope() {
        assertThat(ModuleTester.of(TranslationModule.class).definition().scopes())
                .extracting(scope -> scope.ref(), scope -> scope.title())
                .containsExactly(org.assertj.core.groups.Tuple.tuple(TranslationAgents.LANGUAGE, "Language"));
    }

    @Test
    @DisplayName("every value of the fixture tables resolves, the earlier source texts being derived and exempt")
    void resolvesEveryFixtureLeaf() {
        RESOLVER.assertEveryLeafResolved(Fixtures.table(), LanguageScopeTest::derived);
        RESOLVER.assertEveryLeafResolved(Fixtures.stateful(), LanguageScopeTest::derived);
    }

    @Test
    @DisplayName("a text and everything in it touch its language, an earlier source text nothing, the rest the whole")
    void resolvesByPlace() {
        final String entry = "/entries/{" + Fixtures.START_ID + "}";

        assertThat(resolve(entry + "/texts/ja")).isEqualTo(ScopeTouch.of(TranslationAgents.LANGUAGE, "ja"));
        assertThat(resolve(entry + "/texts/pt-BR/text")).isEqualTo(ScopeTouch.of(TranslationAgents.LANGUAGE,
                "pt-BR"));
        assertThat(resolve(entry + "/texts/ja/dismissed")).isEqualTo(ScopeTouch.of(TranslationAgents.LANGUAGE,
                "ja"));
        assertThat(resolve(entry + "/earlierSources/685d84c2e78e8ec9")).isEqualTo(ScopeTouch.none());
        assertThat(resolve(entry + "/earlierSources")).isEqualTo(ScopeTouch.none());
        for (final String whole : List.of(entry, entry + "/id", entry + "/key", entry + "/note", entry + "/speaker",
                entry + "/maxLength", entry + "/texts", entry + "/contributions", entry + "/glossary", "/locales",
                "/sourceLocale", "/review", "/entries", "/glossary")) {
            assertThat(resolve(whole)).as(whole).isEqualTo(ScopeTouch.all(TranslationAgents.LANGUAGE));
        }
    }

    @Test
    @DisplayName("parts, objects and cells do not exist in a table, so they touch the language scope as a whole")
    void otherTargetsTouchTheWhole() {
        assertThat(RESOLVER.resolve(new ScopeTarget.ObjectFields("objects", "", "x", Set.of())))
                .isEqualTo(ScopeTouch.all(TranslationAgents.LANGUAGE));
        assertThat(RESOLVER.resolve(new ScopeTarget.Cells("cells", "", 0, 0, 1, 1)))
                .isEqualTo(ScopeTouch.all(TranslationAgents.LANGUAGE));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("on random tables, each value resolves exactly by its place, and nothing but derived data is unscoped")
    void resolvesRandomTables(final long seed) {
        final TranslationTable table = RandomTables.table(new Random(seed));
        RESOLVER.assertEveryLeafResolved(table, LanguageScopeTest::derived);
        final List<DocumentPath> leaves = RESOLVER.changedLeaves(RandomTables.table(new Random(-seed)), table);
        final List<String> wrong = new ArrayList<>();
        for (final DocumentPath leaf : leaves) {
            final ScopeTouch expected = expected(leaf);
            final ScopeTouch actual = RESOLVER.resolve(new ScopeTarget.Leaf(leaf));
            if (!expected.equals(actual)) {
                wrong.add(leaf + " -> " + actual + ", expected " + expected);
            }
        }
        assertThat(wrong).as("seed %d", seed).isEmpty();
    }

    @Test
    @DisplayName("the scope offers the project's languages, then those only tables have, by their English names")
    void offersLanguages() {
        final TranslationTable table = new TranslationTable("en", List.of("en", "ja", "qaa"), List.of(),
                false, Map.of());

        assertThat(ModuleTester.of(TranslationModule.class).scopeValues(TranslationAgents.LANGUAGE,
                new ProjectLanguages(Optional.of("en"), List.of("en", "de", "ja")),
                ProjectDocuments.of(List.of(new ProjectDocument<>(TranslationModule.TABLE, "t1", "Dialog", table)))))
                .containsExactly(new ScopeValue("en", "English"), new ScopeValue("de", "German"),
                        new ScopeValue("ja", "Japanese"), new ScopeValue("qaa", "qaa"));
    }

    /**
     * Tells whether a path holds data the module derives from other values and leaves unscoped on purpose.
     *
     * @param path the path
     * @return {@code true} for an earlier source text
     */
    private static boolean derived(@NotNull final DocumentPath path) {
        return path.segments().size() >= 3 && path.segments().get(2).name().equals("earlierSources");
    }

    /**
     * Returns what the rule says a leaf touches.
     *
     * @param leaf the leaf
     * @return the expected touch
     */
    @NotNull
    private static ScopeTouch expected(@NotNull final DocumentPath leaf) {
        final List<DocumentPath.Segment> segments = leaf.segments();
        if (segments.size() >= 4 && segments.getFirst().name().equals("entries") && segments.get(1).element()
                && segments.get(2).name().equals("texts")) {
            return ScopeTouch.of(TranslationAgents.LANGUAGE, segments.get(3).name());
        }
        if (derived(leaf)) {
            return ScopeTouch.none();
        }
        return ScopeTouch.all(TranslationAgents.LANGUAGE);
    }

    /**
     * Resolves one path.
     *
     * @param path the path as the history writes it
     * @return the touch
     */
    @NotNull
    private static ScopeTouch resolve(@NotNull final String path) {
        return RESOLVER.resolve(new ScopeTarget.Leaf(DocumentPath.parse(path)));
    }
}
