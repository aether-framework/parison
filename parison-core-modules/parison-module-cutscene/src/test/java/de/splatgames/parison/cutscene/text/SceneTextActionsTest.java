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


package de.splatgames.parison.cutscene.text;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests who may write the texts of a scene through its action.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneTextActionsTest {

    /**
     * The tester, with Translation, whose action stores the texts.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(CutsceneModule.class).reading(TranslationModule.class);

    /**
     * The id of the scene.
     */
    @NotNull
    private static final String SCENE = "0198d0c0-0000-7000-8000-0000000000c1";

    /**
     * Creates the test class.
     */
    SceneTextActionsTest() {
        // JUnit instantiates it.
    }

    /**
     * Returns a run of the action by a person in a project with the scene.
     *
     * @return the run
     */
    @NotNull
    private static ActionRun<SceneTextActions.WriteTexts, SceneTextActions.WrittenTexts> writing() {
        return TESTER.action(SceneTextActions.WRITE).person("Anna")
                .documents(new ProjectDocument<>(CutsceneApi.SCENE, SCENE, "Harbor", Scene.builder("harbor").build()));
    }

    /**
     * Returns the input of one typed text.
     *
     * @param text the text
     * @return the input
     */
    @NotNull
    private static SceneTextActions.WriteTexts typed(@NotNull final String text) {
        return new SceneTextActions.WriteTexts(SCENE, List.of(new SceneTextActions.Typed("step.s1.line", text,
                Optional.empty(), Optional.empty())));
    }

    @Test
    @DisplayName("somebody who may only read the scene stores no text of it, and the refusal quotes the text")
    void readersWriteNothing() {
        final ActionRunResult<SceneTextActions.WrittenTexts> result = writing()
                .rights(DocumentRef.of(SCENE), DocumentRights.read(CutsceneApi.ID)).run(typed("Mine now"));

        assertThat(result.failed()).isTrue();
        assertThat(String.valueOf(result.failure())).contains("may not change").contains("\"Mine now\"");
    }

    /*
     * Translation answers the first typed text of a project by creating its table; finding the text in that table
     * proves it went on to Translation's owned-text action.
     */

    @Test
    @DisplayName("somebody who may change the scene passes the text on to Translation")
    void changersWrite() {
        final ActionRunResult<SceneTextActions.WrittenTexts> result = writing()
                .rights(DocumentRef.of(SCENE), DocumentRights.change(CutsceneApi.ID)).run(typed("Hello"));

        assertTableHolds(result, "Hello");
    }

    /**
     * Asserts that Translation made its table in the run and that the table holds the text.
     *
     * @param result the run
     * @param text   the text the table must hold
     */
    private static void assertTableHolds(@NotNull final ActionRunResult<?> result, @NotNull final String text) {
        assertThat(result.failed()).as("%s", result.failure()).isFalse();
        result.applied().assertStored();
        assertThat(result.applied().created()).as("Translation made the table").hasSize(1);
        assertThat(result.edits()).filteredOn(Edit.DocumentEdit.class::isInstance).map(Edit.DocumentEdit.class::cast)
                .filteredOn(edit -> edit.action() == Edit.DocumentAction.CREATE).extracting(Edit.DocumentEdit::name)
                .as("the table is named in people's words, not by the module's id").containsExactly("Cutscenes");
        final TranslationTable table = result.applied().document(TranslationModule.TABLE,
                result.applied().created().getFirst());
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.texts().values())
                .anySatisfy(value -> assertThat(value.text()).isEqualTo(text)));
    }
}
