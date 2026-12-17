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

package de.splatgames.parison.examples.voices;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.translation.api.EntryView;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the example voices module that contributes a column to Translation's CSV export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VoicesExamplesTest {

    @Test
    @DisplayName("the voices module contributes its column to Translation and loads without Translation")
    void integratesAndLoadsAlone() {
        final ModuleTester tester = ModuleTester.of(VoicesModule.class);
        final ModulePresence translation = new ModulePresence(ModuleId.of("core.translation"),
                SemanticVersion.parse("0.2.3"), "Translation", List.of(TranslationApi.EXPORT_COLUMNS));

        final IntegrationOutcome outcome = tester.integrate(translation);
        final ModuleDefinition alone = tester.withoutModule(ModuleId.of("core.translation"));

        assertThat(outcome.failed()).isFalse();
        assertThat(outcome.contributions()).singleElement().satisfies(contribution -> {
            assertThat(contribution.point()).isEqualTo(TranslationApi.EXPORT_COLUMNS);
            assertThat(contribution.contributor()).isEqualTo(VoicesModule.ID);
        });
        assertThat(ModuleManifest.of(alone, VoicesModule.class).formatVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("the voice file column names the recording of spoken lines and nothing for the others")
    void voiceFileColumn() {
        final VoiceFileColumn column = new VoiceFileColumn();

        assertThat(column.header()).isEqualTo("voice-file");
        assertThat(column.value(new EntryView("e1", "quest.greeting", Optional.of("Bram")), FormatContext.empty()))
                .hasValue("vo/bram/quest.greeting.ogg");
        assertThat(column.value(new EntryView("e2", "menu.start", Optional.empty()), FormatContext.empty()))
                .isEmpty();
    }
}
