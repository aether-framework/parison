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

package de.splatgames.parison.dialog.texts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.dialog.DialogModule;
import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.texts.DialogTextActions.Typed;
import de.splatgames.parison.dialog.texts.DialogTextActions.WriteTexts;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link DialogTextActions}: what a person types into a conversation reaches Translation, whatever became of
 * the line meanwhile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DialogTextActionsTest {

    /**
     * The id of the conversation.
     */
    @NotNull
    private static final String TALK = "0198d0c0-0000-7000-8000-0000000000d1";

    /**
     * The module under test, with Translation to write into.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(DialogModule.class).reading(TranslationModule.class);

    /**
     * Returns a run of the action on a conversation with one line {@code a}.
     *
     * @return the run
     */
    @NotNull
    private static ActionRun<WriteTexts, OwnedTextResult> writing() {
        return TESTER.action(DialogTextActions.WRITE).person("Anna")
                .documents(new ProjectDocument<>(DialogApi.TYPE, TALK, "Harbor", Talk.dialog(Talk.line("a"))));
    }

    /*
     * Translation answers the first typed text of a project by creating its table; finding the text in that table
     * proves it went on to Translation's owned-text action.
     */

    @Test
    @DisplayName("a typed line goes on to Translation, which makes the table it is stored in")
    void storesALine() {
        assertTableHolds(writing().run(new WriteTexts(TALK, List.of(new Typed("n.a", "Who wrote this?", "")))),
                "Who wrote this?");
    }

    @Test
    @DisplayName("the text of a line somebody deleted meanwhile goes on to Translation as well, it is not refused")
    void storesTheTextOfADeletedLine() {
        assertTableHolds(writing().run(new WriteTexts(TALK, List.of(new Typed("n.gone", "Still mine", "")))),
                "Still mine");
    }

    @Test
    @DisplayName("a line the editor showed with a text whose row is gone meanwhile is stored, not refused")
    void storesTheTextOfALineWhoseRowVanished() {
        assertTableHolds(writing().run(new WriteTexts(TALK, List.of(new Typed("n.a", "Hello you", "Hello")))),
                "Hello you");
    }

    @Test
    @DisplayName("somebody who may only read the conversation stores no line in it, and the refusal quotes the text")
    void readersWriteNothing() {
        final ActionRunResult<OwnedTextResult> result = writing().rights(DocumentRef.of(TALK),
                DocumentRights.read(DialogApi.ID)).run(new WriteTexts(TALK, List.of(new Typed("n.a", "Mine now", ""))));

        assertThat(result.failed()).isTrue();
        assertThat(String.valueOf(result.failure())).contains("may not change").contains("\"Mine now\"");
    }

    @Test
    @DisplayName("a conversation that is not there refuses, and the refusal quotes what was typed")
    void noSuchConversation() {
        final ActionRunResult<OwnedTextResult> result = writing()
                .run(new WriteTexts("0198d0c0-0000-7000-8000-0000000000ff", List.of(new Typed("n.a", "Hello", ""))));
        assertThat(result.failed()).isTrue();
        assertThat(String.valueOf(result.failure())).contains("\"Hello\"");
    }

    @Test
    @DisplayName("a name that is no text of a conversation refuses, and the refusal quotes what was typed")
    void noSuchText() {
        final ActionRunResult<OwnedTextResult> result = writing()
                .run(new WriteTexts(TALK, List.of(new Typed("step.a.text", "Hello", ""))));
        assertThat(result.failed()).isTrue();
        assertThat(String.valueOf(result.failure())).contains("\"Hello\"");
    }

    @Test
    @DisplayName("nothing to write changes nothing")
    void nothing() {
        final ActionRunResult<OwnedTextResult> result = writing().run(new WriteTexts(TALK, List.of()));
        assertThat(result.requireOutput().strings()).isEmpty();
        assertThat(result.edits()).isEmpty();
    }

    @Test
    @DisplayName("a pasted text names the row it came from, so its translations come along; a typed one names none")
    void pasted() {
        final String entry = StableIds.next();
        final Optional<DialogTextActions.Row> row = Optional.of(new DialogTextActions.Row("table-1", entry));
        assertThat(new Typed("n.b", "Hello", "", row).slot().copy())
                .contains(new StringRef(DocumentRef.of("table-1"), entry));
        assertThat(new Typed("n.b", "Hello", "").slot().copy()).isEmpty();
    }

    @Test
    @DisplayName("a row that cannot name a string is refused with the request, before anything is stored")
    void strangeRow() {
        assertThatThrownBy(() -> new DialogTextActions.Row("table-1", "e7"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DialogTextActions.Row("table#1", StableIds.next()))
                .isInstanceOf(IllegalArgumentException.class);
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
        final TranslationTable table = result.applied().document(TranslationModule.TABLE,
                result.applied().created().getFirst());
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.texts().values())
                .anySatisfy(value -> assertThat(value.text()).isEqualTo(text)));
    }
}
