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

import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.translation.api.TranslationApi;
import org.jetbrains.annotations.NotNull;

/**
 * The integration of the example voices module with Translation: the only class of the module, with
 * {@link VoiceFileColumn}, that refers to Translation's API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VoicesTranslation implements ModuleIntegration {

    /**
     * Creates the integration; the module's supplier calls it once Translation loaded.
     */
    VoicesTranslation() {
    }

    /**
     * Contributes the voice file column to Translation's CSV export.
     *
     * @param spec the specification to contribute into
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        // @start region="contributeExportColumn"
        spec.contribute(TranslationApi.EXPORT_COLUMNS, new VoiceFileColumn());
        // @end
    }
}
