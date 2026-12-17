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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.examples.agent.GlossaryApi.AddTerms;
import de.splatgames.parison.examples.agent.GlossaryApi.AddedTerms;
import de.splatgames.parison.examples.agent.GlossaryApi.FindTerms;
import de.splatgames.parison.examples.agent.GlossaryApi.FoundTerms;
import de.splatgames.parison.examples.agent.GlossaryApi.ReviewArguments;
import de.splatgames.parison.examples.agent.GlossaryApi.SetResult;
import de.splatgames.parison.examples.agent.GlossaryApi.SetTerms;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.module.api.testing.AppliedEdits;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.ToolRun;
import de.splatgames.parison.module.api.testing.ToolRunResult;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Runs the example glossary module the way its author would test it: the declaration, the tools on fixture
 * documents, the scope resolver over every value, the prompt and the resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GlossaryModuleTest {

    /**
     * The fixture glossary.
     */
    private static final Glossary WEAPONS = new Glossary(List.of(
            new Glossary.Term("sword", Map.of("de", "Schwert", "ja", "剣")),
            new Glossary.Term("bow", Map.of("de", "Bogen"))));

    @Test
    @DisplayName("declares three tools, a prompt, a resource and the language scope")
    void declaresWhatAgentsUse() {
        final ModuleDefinition definition = ModuleTester.of(GlossaryModule.class).definition();

        assertThat(definition.tools()).extracting(tool -> tool.ref().id())
                .containsExactly("acme.glossary.terms_read", "acme.glossary.terms_add", "acme.glossary.terms_change");
        assertThat(definition.tool(GlossaryApi.TERMS_CHANGE).orElseThrow().intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(definition.tool(GlossaryApi.TERMS_CHANGE).orElseThrow().scopes())
                .containsExactly(GlossaryApi.LANGUAGE);
        assertThat(definition.prompts()).extracting(prompt -> prompt.ref().id())
                .containsExactly("acme.glossary.review_terms");
        assertThat(definition.resources()).extracting(resource -> resource.ref().id())
                .containsExactly("acme.glossary.glossary_csv");
        assertThat(definition.scopes()).extracting(scope -> scope.title()).containsExactly("Language");
        assertThat(definition.document(GlossaryModule.GLOSSARY).orElseThrow().scopes()).isNotNull();
    }

    @Test
    @DisplayName("the change tool proposes one text edit per item, each naming the text it replaces")
    void proposesEdits() {
        final ToolRunResult<SetResult> result = AgentExamples.runTool(WEAPONS);

        assertThat(result.requireOutput()).isEqualTo(new SetResult(1));
        assertThat(result.edits()).containsExactly(new Edit.PathEdit(DocumentRef.of("g1"),
                DocumentPath.parse("/terms/{sword}/translations/ja"), null, StringNode.valueOf("剣")));
    }

    @Test
    @DisplayName("the read tool finds terms by id or translation and stays within its limit")
    void findsTerms() {
        final ProjectDocument<Glossary> weapons = new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons",
                WEAPONS);
        final ToolRunResult<FoundTerms> result = ModuleTester.of(GlossaryModule.class).tool(GlossaryApi.TERMS_READ)
                .documents(weapons).call(new FindTerms("Bo", 10));

        assertThat(result.requireOutput().glossaries()).extracting(FoundTerms.Found::glossary).containsExactly("g1");
        assertThat(result.requireOutput().glossaries().getFirst().terms()).extracting(Glossary.Term::id)
                .containsExactly("bow");
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("every translation resolves to its language, and the scope offers the project's languages")
    void resolvesLanguages() {
        assertThat(AgentExamples.checkScopes(WEAPONS)).isEqualTo(ScopeTouch.of(GlossaryApi.LANGUAGE, "ja"));
        assertThatThrownBy(() -> ModuleTester.of(GlossaryModule.class).scopes(GlossaryModule.GLOSSARY)
                .assertEveryLeafResolved(WEAPONS)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("[/terms/{sword}/id, /terms/{bow}/id]");
        assertThat(ModuleTester.of(GlossaryModule.class).scopeValues(GlossaryApi.LANGUAGE,
                new ProjectLanguages(Optional.of("en"), List.of("en", "ja")), ProjectDocuments.none()))
                .containsExactly(new ScopeValue("en", "en"), new ScopeValue("ja", "ja"));
    }

    @Test
    @DisplayName("the prompt attaches the glossary, and the resource lists and writes it as CSV")
    void rendersAndReads() throws ToolFailure {
        final ProjectDocument<Glossary> weapons = new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons",
                WEAPONS);
        final ModuleTester tester = ModuleTester.of(GlossaryModule.class);

        assertThat(tester.prompt(GlossaryApi.REVIEW).render(new ReviewArguments("g1", "ja")).messages())
                .extracting(PromptMessage::resource)
                .containsExactly(null, ResourceUri.document("test-project", "g1"));
        assertThat(tester.resource(GlossaryApi.GLOSSARY_CSV).documents(weapons).list())
                .extracting(entry -> entry.uri().value())
                .containsExactly("parison://projects/test-project/modules/acme.glossary/glossaries/g1.csv");
        assertThat(tester.resource(GlossaryApi.GLOSSARY_CSV).documents(weapons).read(Map.of("glossary", "g1")))
                .isEqualTo(ResourceContent.text("term,language,text\nsword,de,Schwert\nsword,ja,剣\nbow,de,Bogen\n",
                        "text/csv"));
        assertThat(AgentExamples.documentPath()).hasToString("/entries/{019a}/texts/ja/text");
    }

    @Test
    @DisplayName("the add tool appends new terms, leaves known ones alone, and the host stores exactly that")
    void addsTerms() {
        final ToolRunResult<AddedTerms> result = ModuleTester.of(GlossaryModule.class).tool(GlossaryApi.TERMS_ADD)
                .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", WEAPONS))
                .call(new AddTerms("g1", List.of(new AddTerms.NewTerm("dagger", Map.of("ja", "短剣")),
                        new AddTerms.NewTerm("sword", Map.of("ja", "刀")))));

        assertThat(result.requireOutput()).isEqualTo(new AddedTerms(1, List.of("sword")));
        final Glossary after = AgentExamples.applied(result);
        assertThat(after.terms()).extracting(Glossary.Term::id).containsExactly("sword", "bow", "dagger");
        assertThat(after.terms().getFirst().translations()).containsEntry("ja", "剣");
        assertThat(after.terms().getLast().translations()).containsExactly(Map.entry("ja", "短剣"));
    }

    @Test
    @DisplayName("a translator of Japanese alone may change Japanese; a German change of theirs is out of scope")
    void narrowedCaller() {
        assertThat(AgentExamples.narrowedRun(WEAPONS)).containsExactly(
                DocumentPath.parse("/terms/{sword}/translations/de"));

        final ToolRun<SetTerms, SetResult> run = ModuleTester.of(GlossaryModule.class).tool(GlossaryApi.TERMS_CHANGE)
                .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", WEAPONS));
        final SetTerms japanese = new SetTerms("g1", List.of(new SetTerms.Item("bow", "ja", Optional.empty(), "弓")));
        final AppliedEdits narrowed = run.narrowedTo(GlossaryApi.LANGUAGE, "ja").call(japanese).applied();
        assertThat(narrowed.assertStored().outOfScope()).isEmpty();
        assertThat(narrowed.touched()).isEqualTo(ScopeTouch.of(GlossaryApi.LANGUAGE, "ja"));
        assertThat(run.narrowedTo(GlossaryApi.LANGUAGE).call(japanese).applied().outOfScope())
                .as("narrowed to no value, every change of the scope is out of it")
                .containsExactly(DocumentPath.parse("/terms/{bow}/translations/ja"));
        assertThat(run.call(japanese).applied().outOfScope()).as("a caller narrowed by nothing").isEmpty();
        assertThat(AgentExamples.changedLeaves(WEAPONS, narrowed.document(GlossaryModule.GLOSSARY, "g1")))
                .containsExactly(DocumentPath.parse("/terms/{bow}/translations/ja"));
        assertThatThrownBy(() -> run.narrowedTo(ScopeRef.of(GlossaryModule.ID, "season"), "summer"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("declares no scope");
    }

    @Test
    @DisplayName("a change against a text someone else changed meanwhile is refused, and nothing is stored")
    void refusesStaleChanges() {
        final ToolRun<SetTerms, SetResult> run = ModuleTester.of(GlossaryModule.class).tool(GlossaryApi.TERMS_CHANGE)
                .documents(new ProjectDocument<>(GlossaryModule.GLOSSARY, "g1", "Weapons", WEAPONS));

        final AppliedEdits stale = run.call(new SetTerms("g1", List.of(
                new SetTerms.Item("bow", "ja", Optional.empty(), "弓"),
                new SetTerms.Item("sword", "de", Optional.of("Klinge"), "Degen")))).applied();
        final AppliedEdits fresh = run.call(new SetTerms("g1", List.of(
                new SetTerms.Item("sword", "de", Optional.of("Schwert"), "Degen")))).applied();

        assertThat(stale.stored()).isFalse();
        assertThat(stale.refused()).hasSize(1);
        assertThat(stale.document(GlossaryModule.GLOSSARY, "g1")).isEqualTo(WEAPONS);
        assertThat(fresh.assertStored().document(GlossaryModule.GLOSSARY, "g1").terms().getFirst().translations())
                .containsEntry("de", "Degen");
    }

    @Test
    @DisplayName("an input beyond a field's bound is refused before the tool runs; the schema says why")
    void boundsTheInput() {
        final ToolRunResult<FoundTerms> result = ModuleTester.of(GlossaryModule.class).tool(GlossaryApi.TERMS_READ)
                .call(new FindTerms("", 500));
        final ObjectNode schema = AgentExamples.schema();

        assertThat(result.failure()).contains("500 is above the greatest value 200");
        assertThat(schema.at("/properties/limit/maximum").intValue()).isEqualTo(200);
        assertThat(schema.at("/properties/text/examples/0").stringValue()).isEqualTo("sword");
        assertThat(schema.at("/required")).hasSize(2);
    }
}
