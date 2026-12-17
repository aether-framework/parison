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

package de.splatgames.parison.translation.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.lang.reflect.Modifier;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link TranslationApi} and {@link EntryView}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationApiTest {

    @Test
    @DisplayName("the export column point is core.translation/export-columns@1 of type ExportColumn")
    void exportColumnsPoint() {
        assertThat(TranslationApi.ID.value()).isEqualTo("core.translation");
        assertThat(TranslationApi.EXPORT_COLUMNS.id()).isEqualTo("core.translation/export-columns@1");
        assertThat(TranslationApi.EXPORT_COLUMNS.owner()).isEqualTo(TranslationApi.ID);
        assertThat(TranslationApi.EXPORT_COLUMNS.type()).isEqualTo(ExportColumn.class);
    }

    @Test
    @DisplayName("an entry view refuses null components")
    void entryViewRefusesNull() {
        assertThatNullPointerException().isThrownBy(() -> new EntryView(null, "a", Optional.empty()))
                .withMessage("id");
        assertThatNullPointerException().isThrownBy(() -> new EntryView("e1", null, Optional.empty()))
                .withMessage("key");
        assertThatNullPointerException().isThrownBy(() -> new EntryView("e1", "a", null))
                .withMessage("speaker");
    }

    @Test
    @DisplayName("the API package holds only interfaces, records and the constants class")
    void onlyTypes() {
        assertThat(ExportColumn.class.isInterface()).isTrue();
        assertThat(EntryView.class.isRecord()).isTrue();
        assertThat(TranslationApi.class.getDeclaredConstructors()).allSatisfy(constructor ->
                assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue());
    }
}
