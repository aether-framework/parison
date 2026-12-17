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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.translation.api.EntryView;
import de.splatgames.parison.translation.api.ExportColumn;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A fake second module for the tests, {@code acme.broken}, whose contributed column fails on the second entry of a
 * table, after it gave a value for the first.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BrokenModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.broken");

    /**
     * The message of what the column throws.
     */
    public static final String FAILURE = "no recording for menu.quit";

    /**
     * Creates the module.
     */
    public BrokenModule() {
        // Stateless.
    }

    /**
     * Declares the module, its optional dependency on Translation and the integration with it.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Broken");
        final ModuleId translation = ModuleId.of("core.translation");
        module.optionalDependency(translation, "^0.1.0")
                .integration(translation, () -> new Integration());
    }

    /**
     * The integration with Translation: it contributes the failing column.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Integration implements ModuleIntegration {

        /**
         * Creates the integration.
         */
        Integration() {
            // Stateless.
        }

        /**
         * Contributes the failing column.
         *
         * @param spec the specification to contribute into
         */
        @Override
        public void define(@NotNull final IntegrationSpec spec) {
            spec.contribute(TranslationApi.EXPORT_COLUMNS, new FailingColumn());
        }
    }

    /**
     * A column that gives the key of each entry and fails for {@code menu.quit}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingColumn implements ExportColumn {

        /**
         * Creates the column.
         */
        FailingColumn() {
            // Stateless.
        }

        /**
         * Returns the name of the column.
         *
         * @return {@code line}
         */
        @NotNull
        @Override
        public String header() {
            return "line";
        }

        /**
         * Returns the key of an entry, and fails for {@code menu.quit}.
         *
         * @param entry   the entry
         * @param context the export's view of the project
         * @return the key
         * @throws IllegalStateException for the entry {@code menu.quit}
         */
        @NotNull
        @Override
        public Optional<String> value(@NotNull final EntryView entry, @NotNull final FormatContext context) {
            if (entry.key().equals("menu.quit")) {
                throw new IllegalStateException(FAILURE);
            }
            return Optional.of(entry.key());
        }
    }
}
