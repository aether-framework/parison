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

import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.translation.TranslationModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that the table of the characters' texts reads in every person's language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CharacterTextsTest {

    /**
     * Creates the test class.
     */
    CharacterTextsTest() {
    }

    @Test
    @DisplayName("the table made for the characters' texts has the module's own name, which tables are shown under")
    void namesTheTableAfterTheModule() {
        assertThat(CharacterTexts.TABLE_NAME)
                .isEqualTo(ModuleTester.of(NpcModule.class).definition().displayName());
        assertThat(ModuleTester.of(TranslationModule.class).definition().document(TranslationModule.TABLE))
                .hasValueSatisfying(table -> assertThat(table.namedAfterModules()).isTrue());
    }
}
