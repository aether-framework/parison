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
package de.splatgames.parison.examples.letters;

import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.TextOwner;
import org.jetbrains.annotations.NotNull;

/**
 * Tells Translation which texts a letter has.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LettersOnTranslation implements ModuleIntegration {

    /**
     * Creates the integration; the module's supplier calls it once Translation loaded.
     */
    LettersOnTranslation() {
    }

    /**
     * Contributes the texts of letters.
     *
     * @param spec the specification to contribute into
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        // @start region="contributeTextOwner"
        spec.contribute(TranslationApi.TEXT_OWNERS, TextOwner.of(LettersModule.LETTER, LetterTexts::of));
        // @end
    }
}
