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

package de.splatgames.parison.dialog.example;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.api.document.Dialog;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.TranslationModule;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link ExampleAction}: the copy is stored with its words or not at all.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ExampleAction")
final class ExampleActionTest {

    /**
     * The id of the conversation the examples are copied into.
     */
    private static final String DIALOG = "0193b0a0-0000-7000-8000-00000000d1a1";

    /**
     * Runs the copy action.
     *
     * @param tester  the module under test
     * @param dialog  the stored conversation
     * @param example the example's name
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExampleAction.CopiedExample> copy(@NotNull final ModuleTester tester,
                                                                     @NotNull final Dialog dialog,
                                                                     @NotNull final String example) {
        return tester.action(ExampleAction.COPY).documents(new ProjectDocument<>(DialogApi.TYPE, DIALOG, "Talk",
                dialog)).run(new ExampleAction.CopyExample(DIALOG, example, "ja"));
    }

    /*
     * Translation answers the first words of a project by creating its table; finding the words in that table proves
     * the copy went on to Translation's owned-text action with them; copying twice into one conversation is tested
     * on the copy itself.
     */

    @Test
    @DisplayName("the copied steps take their words on to Translation, which makes the table they are stored in")
    void wordsGoToTranslation() {
        final ModuleTester tester = ModuleTester.of(DialogModule.class).reading(TranslationModule.class);

        final ActionRunResult<ExampleAction.CopiedExample> result = copy(tester, Talk.dialog(List.of()), "hub");

        assertThat(result.failed()).as("%s", result.failure()).isFalse();
        result.applied().assertStored();
        assertThat(result.applied().created()).as("Translation made the table").hasSize(1);
        assertThat(result.applied().document(TranslationModule.TABLE, result.applied().created().getFirst())
                .entries()).as("the table holds the copied words").isNotEmpty();
    }

    @Test
    @DisplayName("without Translation nothing is copied, so no step is left without its words")
    void nothingWithoutTranslation() {
        final ActionRunResult<ExampleAction.CopiedExample> result = copy(ModuleTester.of(DialogModule.class),
                Talk.dialog(List.of()), "quest");

        // A failed action stores none of its edits.
        assertThat(result.failed()).isTrue();
    }

    @Test
    @DisplayName("an unknown example or conversation copies nothing and says so")
    void unknownCopiesNothing() {
        final ModuleTester tester = ModuleTester.of(DialogModule.class).reading(TranslationModule.class);

        assertThat(copy(tester, Talk.dialog(List.of()), "dragon").failure()).contains("nothing was copied");
        assertThat(tester.action(ExampleAction.COPY).run(new ExampleAction.CopyExample(DIALOG, "greeting", "en"))
                .failure()).contains("nothing was copied");
    }
}
