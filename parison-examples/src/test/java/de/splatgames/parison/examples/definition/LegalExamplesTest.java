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

package de.splatgames.parison.examples.definition;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the legal example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LegalExamplesTest {

    @Test
    @DisplayName("the legal example declares a checked license, a third-party component and a translated notice")
    void declaresLegal() {
        final ModuleDefinition definition = ModuleDefinition.of(new ExampleModule());

        assertThat(definition.legal()).isPresent();
        assertThat(definition.legal().get().license()).contains("Apache-2.0");
        assertThat(definition.legal().get().thirdParty()).hasSize(1);
        assertThat(definition.legal().get().noticeTranslations()).containsExactlyEntriesOf(
                Map.of("de", "Quest-Dateien sind einfaches JSON."));
    }

    private static final class ExampleModule implements ParisonModule {

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ModuleId.of("acme.legal")).version("1.0.0").requiresHost("^0.1").displayName("Legal");
            LegalExamples.declareLegal(module);
        }
    }
}
