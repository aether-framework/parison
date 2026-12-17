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


package de.splatgames.parison.npc.integration.translation;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.action.DocumentRights;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests who may write the texts of a character through its action.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterTextActionsTest {

    /**
     * The tester, with Translation, whose action stores the texts.
     */
    @NotNull
    private static final ModuleTester TESTER = ModuleTester.of(NpcModule.class).reading(TranslationModule.class);

    /**
     * The id of the character.
     */
    @NotNull
    private static final String MIRA = "0198d0c0-0000-7000-8000-0000000000e1";

    /**
     * Creates the test class.
     */
    CharacterTextActionsTest() {
        // JUnit instantiates it.
    }

    /**
     * Returns a run of the action by a person in a project with the character.
     *
     * @return the run
     */
    @NotNull
    private static ActionRun<CharacterTextActions.WriteText, CharacterTextActions.WrittenText> writing() {
        return TESTER.action(CharacterTextActions.WRITE).person("Anna")
                .documents(new ProjectDocument<>(NpcApi.CHARACTER, MIRA, "Mira", new CharacterContent("mira",
                        List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(), Map.of(),
                        OptionalInt.empty())));
    }

    @Test
    @DisplayName("somebody who may only read the character stores no text of it, and the refusal quotes the text")
    void readersWriteNothing() {
        final ActionRunResult<CharacterTextActions.WrittenText> result = writing()
                .rights(DocumentRef.of(MIRA), DocumentRights.read(NpcApi.ID))
                .run(new CharacterTextActions.WriteText(MIRA, "name", "Mine now", Optional.empty()));

        assertThat(result.failed()).isTrue();
        assertThat(String.valueOf(result.failure())).contains("may not change").contains("\"Mine now\"");
    }

    /*
     * Translation answers the first typed text of a project by creating its table; finding the text in that table
     * proves it went on to Translation's owned-text action.
     */

    @Test
    @DisplayName("somebody who may change the character passes the text on to Translation")
    void changersWrite() {
        final ActionRunResult<CharacterTextActions.WrittenText> result = writing()
                .rights(DocumentRef.of(MIRA), DocumentRights.change(NpcApi.ID))
                .run(new CharacterTextActions.WriteText(MIRA, "name", "Hello", Optional.empty()));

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
        final TranslationTable table = result.applied().document(TranslationModule.TABLE,
                result.applied().created().getFirst());
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.texts().values())
                .anySatisfy(value -> assertThat(value.text()).isEqualTo(text)));
    }
}
