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
package de.splatgames.parison.cutscene.example;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.example.ExampleAction.CopiedExample;
import de.splatgames.parison.cutscene.example.ExampleAction.CopyExample;
import de.splatgames.parison.cutscene.example.ExampleTexts.FillExample;
import de.splatgames.parison.cutscene.example.ExampleTexts.FilledExample;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TranslationTable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests writing the words of a copied example: every line in English, German and Japanese, never twice, and only for
 * an example scene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExampleTextsTest {

    /**
     * Creates the test class.
     */
    ExampleTextsTest() {
        // Nothing to initialize.
    }

    /**
     * The words of every step land in one table, each in the three languages.
     */
    @Test
    @DisplayName("every step's words are kept in three languages")
    void threeLanguages() {
        final ProjectDocument<Scene> scene = copied();

        final ActionRunResult<FilledExample> result = run(scene).run(new FillExample(scene.id()));

        result.applied().assertStored();
        final DocumentRef created = result.applied().created().getFirst();
        final TranslationTable table = result.applied().document(TranslationModule.TABLE, created);
        final int steps = ExampleWords.read().steps().size();
        assertThat(result.requireOutput().texts()).isEqualTo(steps);
        assertThat(result.edits()).filteredOn(Edit.DocumentEdit.class::isInstance).map(Edit.DocumentEdit.class::cast)
                .filteredOn(edit -> edit.action() == Edit.DocumentAction.CREATE).extracting(Edit.DocumentEdit::name)
                .as("the table is named in people's words, not by the module's id").containsExactly("Cutscenes");
        assertThat(table.entries()).hasSize(steps).allSatisfy(entry ->
                assertThat(entry.texts()).containsKeys("en", "de", "ja"));
        assertThat(table.entries()).anySatisfy(entry ->
                assertThat(entry.texts().get("de").text()).isEqualTo(ExampleWords.read().steps().getFirst()
                        .says().get("de")));
    }

    /**
     * Asking again, as after a lost answer, changes nothing.
     */
    @Test
    @DisplayName("asking again changes nothing")
    void again() {
        final ProjectDocument<Scene> scene = copied();
        final ActionRunResult<FilledExample> first = run(scene).run(new FillExample(scene.id()));
        final DocumentRef created = first.applied().created().getFirst();
        final ProjectDocument<TranslationTable> table = new ProjectDocument<>(TranslationModule.TABLE, created.id(),
                "Cutscenes", first.applied().document(TranslationModule.TABLE, created));

        final ActionRunResult<FilledExample> second = run(scene).documents(table).run(new FillExample(scene.id()));

        assertThat(second.edits()).isEmpty();
        assertThat(second.requireOutput().texts()).isEqualTo(ExampleWords.read().steps().size());
    }

    /**
     * A scene that is no copy of the example gets no words.
     */
    @Test
    @DisplayName("a scene that is no example gets nothing")
    void notExample() {
        final ProjectDocument<Scene> scene = new ProjectDocument<>(CutsceneApi.SCENE,
                "0193b0a0-0000-7000-8000-00000000cccc", "Pier", Scene.builder("pier").build());

        final ActionRunResult<FilledExample> result = run(scene).run(new FillExample(scene.id()));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    /**
     * A scene that is not there gets nothing.
     */
    @Test
    @DisplayName("a missing scene gets nothing")
    void missing() {
        final ActionRunResult<FilledExample> result = ModuleTester.of(CutsceneModule.class)
                .reading(TranslationModule.class).action(ExampleTexts.FILL)
                .run(new FillExample("0193b0a0-0000-7000-8000-00000000dddd"));

        assertThat(result.failed()).isTrue();
        assertThat(result.edits()).isEmpty();
    }

    /**
     * Copies the example and returns its scene as stored.
     *
     * @return the scene
     */
    @NotNull
    private static ProjectDocument<Scene> copied() {
        final ActionRunResult<CopiedExample> copy = ModuleTester.of(CutsceneModule.class).reading(MapModule.class)
                .reading(NpcModule.class).action(ExampleAction.COPY).run(new CopyExample("de", "texts"));
        final String id = copy.requireOutput().scene();
        return new ProjectDocument<>(CutsceneApi.SCENE, id, "Beispiel", copy.applied().document(CutsceneApi.SCENE,
                id));
    }

    /**
     * Starts a run over a scene.
     *
     * @param scene the scene
     * @return the run
     */
    @NotNull
    private static ActionRun<FillExample, FilledExample> run(@NotNull final ProjectDocument<Scene> scene) {
        return ModuleTester.of(CutsceneModule.class).reading(TranslationModule.class).action(ExampleTexts.FILL)
                .documents(scene);
    }
}
