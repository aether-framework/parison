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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.translation.TranslationModule;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests what a pasted line brings along: every translation of the same words, and none of other words.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PastedTextsTest {

    /**
     * The table the line is copied from.
     */
    private static final String SOURCE = "019a0000-0000-7000-8000-0000000000aa";

    /**
     * The copied row, with a translation and a language the other table does not have.
     */
    private static final TranslationTable.Entry COPIED = TranslationTable.Entry.create("play.a", Map.of(
            "en", TranslationTable.Text.of("Hello"), "de", TranslationTable.Text.of("Hallo"),
            "fr", TranslationTable.Text.of("Salut")), Optional.empty());

    /**
     * Creates the test.
     */
    PastedTextsTest() {
        // Nothing to initialize.
    }

    @Test
    @DisplayName("the same words bring their translations, which are up to date and only in languages the table has")
    void brings() {
        final TranslationTable.Entry pasted = this.paste("Hello", Map.of());

        assertThat(pasted.texts()).containsOnlyKeys("en", "de");
        assertThat(pasted.texts().get("de").text()).isEqualTo("Hallo");
        assertThat(pasted.texts().get("de").basis()).hasValue(TextHash.of("Hello"));
    }

    @Test
    @DisplayName("other words bring nothing, and a translation the row has is never replaced")
    void leaves() {
        assertThat(this.paste("Hello!", Map.of()).texts()).containsOnlyKeys("en");
        assertThat(this.paste("Hello", Map.of("de", TranslationTable.Text.of("Moin"))).texts().get("de").text())
                .isEqualTo("Moin");
    }

    /**
     * Pastes into a row of another table.
     *
     * @param words the words of the row
     * @param texts its translations
     * @return the row
     */
    @NotNull
    private TranslationTable.Entry paste(@NotNull final String words,
                                         @NotNull final Map<String, TranslationTable.Text> texts) {
        final Map<String, TranslationTable.Text> all = new LinkedHashMap<>(texts);
        all.put("en", TranslationTable.Text.of(words));
        final TranslationTable.Entry entry = TranslationTable.Entry.create("play.b", all, Optional.empty());
        final TranslationTable table = new TranslationTable("en", List.of("en", "de"), List.of(entry));
        return PastedTexts.into(table, entry, Optional.of(StringRef.of(SOURCE, COPIED.id())), List.of(
                new ProjectDocument<>(TranslationModule.TABLE, SOURCE, "Play", new TranslationTable("en",
                        List.of("en", "de", "fr"), List.of(COPIED)))));
    }
}
