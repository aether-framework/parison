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
package de.splatgames.parison.examples.agent;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ScopeRun;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the examples of scope touches, resource addresses and the prompt and resource runs, and checks that the
 * glossary's resolver reports changes above a translation as touching every language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GlossaryContentTest {

    /**
     * The first fixture glossary.
     */
    private static final ProjectDocument<Glossary> WEAPONS = new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1",
            "Weapons", new Glossary(List.of(new Glossary.Term("sword", Map.of("de", "Schwert", "ja", "剣")))));

    /**
     * The second fixture glossary.
     */
    private static final ProjectDocument<Glossary> ARMOR = new ProjectDocument<>(GlossaryModule.GLOSSARY, "g2",
            "Armor", new Glossary(List.of(new Glossary.Term("shield", Map.of("de", "Schild")))));

    @Test
    @DisplayName("touches combine by value, and removing a term touches every language")
    void touches() {
        final ScopeRun<Glossary> scopes = ModuleTester.of(GlossaryModule.class).scopes(GlossaryModule.GLOSSARY);

        assertThat(AgentContentExamples.combineTouches()).containsExactly(
                new ScopeTouch(Map.of("language", Set.of("de", "ja"))), ScopeTouch.all(GlossaryApi.LANGUAGE));
        assertThat(scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/terms/{sword}"))))
                .isEqualTo(ScopeTouch.all(GlossaryApi.LANGUAGE));
        assertThat(scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/terms/{sword}/translations"))))
                .isEqualTo(ScopeTouch.all(GlossaryApi.LANGUAGE));
        assertThat(scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/terms/{sword}/translations/de"))))
                .isEqualTo(ScopeTouch.of(GlossaryApi.LANGUAGE, "de"));
    }

    @Test
    @DisplayName("an address names its project, module and glossary")
    void address() {
        assertThat(AgentContentExamples.address())
                .isEqualTo(new ResourceUri("parison://projects/p1/modules/acme.glossary/glossaries/g1.csv"));
    }

    @Test
    @DisplayName("the prompt renders from a client's text, and the CSV reads, lists and forgets")
    void promptAndResource() throws ToolFailure {
        assertThat(AgentContentExamples.renderPrompt(WEAPONS).messages()).extracting(PromptMessage::resource)
                .containsExactly(null, ResourceUri.document("test-project", "g1"));
        assertThat(AgentContentExamples.readResource(WEAPONS, ARMOR))
                .isEqualTo(ResourceContent.text("term,language,text\nsword,de,Schwert\nsword,ja,剣\n", "text/csv"));
    }
}
