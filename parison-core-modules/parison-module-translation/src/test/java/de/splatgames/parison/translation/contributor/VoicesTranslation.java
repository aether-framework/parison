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

package de.splatgames.parison.translation.contributor;

import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.translation.api.EntryView;
import de.splatgames.parison.translation.api.ExportColumn;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The integration of {@link VoicesModule} with Translation: it contributes the column of voice files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VoicesTranslation implements ModuleIntegration {

    /**
     * Creates the integration; the module's supplier calls it once Translation loaded.
     */
    VoicesTranslation() {
        // Stateless.
    }

    /**
     * Contributes the voice file column.
     *
     * @param spec the specification to contribute into
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        spec.contribute(TranslationApi.EXPORT_COLUMNS, new VoiceFileColumn());
    }

    /**
     * The voice file of each spoken line, {@code vo/<speaker>/<key>.ogg}, and nothing for lines nobody speaks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class VoiceFileColumn implements ExportColumn {

        /**
         * Creates the column.
         */
        VoiceFileColumn() {
            // Stateless.
        }

        /**
         * Returns the name of the column.
         *
         * @return {@code voice-file}
         */
        @NotNull
        @Override
        public String header() {
            return "voice-file";
        }

        /**
         * Returns the voice file of a spoken line.
         *
         * @param entry   the entry
         * @param context the export's view of the project
         * @return the file, or empty for a line without a speaker
         */
        @NotNull
        @Override
        public Optional<String> value(@NotNull final EntryView entry, @NotNull final FormatContext context) {
            return entry.speaker().map(speaker -> "vo/" + speaker.toLowerCase(Locale.ROOT) + "/" + entry.key()
                    + ".ogg");
        }
    }
}
