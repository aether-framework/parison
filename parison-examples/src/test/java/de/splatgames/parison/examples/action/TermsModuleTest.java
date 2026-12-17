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
package de.splatgames.parison.examples.action;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.examples.action.TermsApi.Translate;
import de.splatgames.parison.examples.action.TermsApi.Translated;
import de.splatgames.parison.examples.agent.Glossary;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the example terms module's action the way its author would test it: on fixture documents, as a named person,
 * once with edits and once refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TermsModuleTest {

    /**
     * Creates the test.
     */
    TermsModuleTest() {
    }

    /**
     * Returns a glossary with one term that has an English translation.
     *
     * @return the fixture document
     */
    @NotNull
    private static ProjectDocument<Glossary> glossary() {
        return new ProjectDocument<>(TermsApi.GLOSSARY, "g1", "Weapons",
                new Glossary(List.of(new Glossary.Term("sword", Map.of("en", "Sword")))));
    }

    /**
     * The action replaces the translation it read, as the person who ran it, and answers with the old text.
     */
    @Test
    @DisplayName("sets a translation as the person and answers with the text it replaced")
    void translates() {
        final ActionRunResult<Translated> result = ModuleTester.of(TermsModule.class)
                .action(TermsApi.TRANSLATE)
                .documents(glossary())
                .person("Aiko")
                .run(new Translate("g1", "sword", "en", "Blade"));

        assertThat(result.requireOutput()).isEqualTo(new Translated("Sword", "Aiko"));
        assertThat(result.edits()).hasSize(1);
        assertThat(result.applied().json(DocumentRef.of("g1")).path("terms").path(0).path("translations")
                .path("en").asString()).isEqualTo("Blade");
    }

    /**
     * A language the term has no translation in yet is added, with nothing to replace.
     */
    @Test
    @DisplayName("adds a translation in a new language")
    void addsALanguage() {
        final ActionRunResult<Translated> result = ModuleTester.of(TermsModule.class).action(TermsApi.TRANSLATE)
                .documents(glossary()).run(new Translate("g1", "sword", "ja", "剣"));

        assertThat(result.requireOutput().previous()).isEmpty();
        assertThat(result.applied().json(DocumentRef.of("g1")).path("terms").path(0).path("translations")
                .path("ja").asString()).isEqualTo("剣");
    }

    /**
     * A term that does not exist is refused with a sentence for the person, and nothing is changed.
     */
    @Test
    @DisplayName("a missing term is refused with a sentence and changes nothing")
    void refusesAMissingTerm() {
        final ActionRunResult<Translated> result = ModuleTester.of(TermsModule.class).action(TermsApi.TRANSLATE)
                .documents(glossary()).run(new Translate("g1", "shield", "en", "Shield"));

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).isEqualTo("The glossary has no term shield.");
        assertThat(result.edits()).isEmpty();
        assertThat(result.applied().json(DocumentRef.of("g1")).path("terms").path(0).path("translations")
                .path("en").asString()).isEqualTo("Sword");
    }

    /**
     * A glossary that does not exist, or that the person cannot see, is refused the same way.
     */
    @Test
    @DisplayName("a missing glossary is refused with a sentence")
    void refusesAMissingGlossary() {
        final ActionRunResult<Translated> result = ModuleTester.of(TermsModule.class).action(TermsApi.TRANSLATE)
                .documents(glossary()).run(new Translate("g9", "sword", "en", "Blade"));

        assertThat(result.failure()).isEqualTo("There is no glossary g9.");
        assertThat(result.edits()).isEmpty();
    }
}
