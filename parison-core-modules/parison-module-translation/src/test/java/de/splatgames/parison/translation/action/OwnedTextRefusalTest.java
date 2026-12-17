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

package de.splatgames.parison.translation.action;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.api.owned.OwnedTextResult;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests that a refused text is named by what it says, never by its slot, which no person has ever seen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextRefusalTest {

    /**
     * The module that owns the text.
     */
    @NotNull
    private static final ModuleId OWNER = ModuleId.of("test.stage");

    /**
     * The document that owns the text.
     */
    @NotNull
    private static final DocumentRef SCENE = DocumentRef.of("019a0000-0000-7000-8000-0000000000aa");

    /**
     * The slot of the text.
     */
    @NotNull
    private static final String SLOT = "paragraph.p0";

    /**
     * Creates the test class.
     */
    OwnedTextRefusalTest() {
        // Nothing to initialize.
    }

    /**
     * Writes over a text somebody else changed meanwhile.
     *
     * @param shown    the text the person saw
     * @param stored   the text that is stored
     * @param expected the start of the sentence
     */
    @ParameterizedTest
    @CsvSource(quoteCharacter = '\'', value = {
            "Hello, Hello Ben, 'Someone changed \"Hello\" to \"Hello Ben\" while you were typing'",
            "'', Hello Ben, 'Someone wrote \"Hello Ben\" here while you were typing'",
            "Hello, '', 'Someone cleared \"Hello\" while you were typing'"})
    @DisplayName("a text somebody else changed is refused with what they did and what was typed")
    void changed(@NotNull final String shown, @NotNull final String stored, @NotNull final String expected) {
        final ActionRunResult<OwnedTextResult> result = write(stored, shown);

        assertThat(result.edits()).isEmpty();
        assertThat(result.failure()).startsWith(expected).endsWith("Your text: \"Hello you\"").doesNotContain(SLOT);
    }

    @Test
    @DisplayName("a text without a row is refused with what was typed")
    void missing() {
        final ActionRunResult<OwnedTextResult> result = ModuleTester.of(TranslationModule.class)
                .action(OwnedText.ACTION).calledBy(OWNER).run(OwnedText.write(SCENE, OWNER, SLOT, "Hello you", ""));

        assertThat(result.edits()).isEmpty();
        assertThat(result.failure()).contains("\"Hello you\"", "not stored").doesNotContain(SLOT);
    }

    @Test
    @DisplayName("a text whose row is gone is refused when an agent read a text there, and stored when not")
    void missingSeen() {
        final ActionRunResult<OwnedTextResult> seen = ModuleTester.of(TranslationModule.class)
                .action(OwnedText.ACTION).calledBy(OWNER).caller(new ToolCaller("Anna", "Lektor-Bot"))
                .run(OwnedText.write(SCENE, OWNER, "scene.pier",
                        List.of(new OwnedText.Slot(SLOT, Optional.of("Hello you"), Optional.of("Hello"),
                                Optional.empty()))));
        final ActionRunResult<OwnedTextResult> unseen = ModuleTester.of(TranslationModule.class)
                .action(OwnedText.ACTION).calledBy(OWNER).run(OwnedText.write(SCENE, OWNER, "scene.pier",
                        List.of(new OwnedText.Slot(SLOT, Optional.of("Hello you"), Optional.of(""),
                                Optional.empty()))));

        assertThat(seen.edits()).isEmpty();
        assertThat(seen.failure()).startsWith("Someone cleared \"Hello\" while you were typing")
                .endsWith("Your text: \"Hello you\"");
        assertThat(unseen.failure()).isNull();
        assertThat(unseen.edits()).isNotEmpty();
    }

    @Test
    @DisplayName("a person's text whose row is gone is stored whatever the editor showed, so no typed text is lost")
    void missingTypedByAPerson() {
        final ActionRunResult<OwnedTextResult> typed = ModuleTester.of(TranslationModule.class)
                .action(OwnedText.ACTION).calledBy(OWNER).run(OwnedText.write(SCENE, OWNER, "scene.pier",
                        List.of(new OwnedText.Slot(SLOT, Optional.of("Hello you"), Optional.of("Hello"),
                                Optional.empty()))));

        assertThat(typed.failure()).isNull();
        assertThat(typed.requireOutput().string(SLOT)).hasValueSatisfying(
                string -> assertThat(string.text()).isEqualTo("Hello you"));
    }

    /**
     * Writes a text whose row is there.
     *
     * @param stored the text of the row
     * @param shown  the text the person saw
     * @return the result
     */
    @NotNull
    private static ActionRunResult<OwnedTextResult> write(@NotNull final String stored, @NotNull final String shown) {
        final TranslationTable empty = new TranslationTable("en", List.of("en"), List.of());
        final TranslationTable table = empty.withEntries(List.of(OwnedRows.newRow(empty,
                OwnerRef.of(SCENE.id(), SLOT, OWNER), "harbor.p0", Optional.of(stored))));
        return ModuleTester.of(TranslationModule.class).action(OwnedText.ACTION).calledBy(OWNER)
                .documents(new ProjectDocument<>(TranslationModule.TABLE,
                        "019a0000-0000-7000-8000-0000000000bb", "Stage", table))
                .run(OwnedText.write(SCENE, OWNER, SLOT, "Hello you", shown));
    }
}
