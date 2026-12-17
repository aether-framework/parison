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

package de.splatgames.parison.server.workspace.onboarding.scribe;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A dialogue writing sketch for the onboarding tests: writing is done in the source language, checking per language,
 * sketching in no language; writing has a scene, and the module a cover.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScribeModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.scribe");

    /**
     * The page document type.
     */
    public static final DocumentType<Page> PAGE = DocumentType.of(ID, "page", Page.class);

    /**
     * Creates the module.
     */
    public ScribeModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Scribe");
        module.illustration("write-lines").pointTo("pen").click().layerIn("line").still().hold(800);
        module.illustration("scribe");
        module.coverIllustration("scribe");
        module.activity("write-lines").displayName("Write lines").inSourceLanguage().illustration("write-lines");
        module.activity("check-lines").displayName("Check lines").perLanguage();
        module.activity("sketch").displayName("Sketch scenes");
        module.document(PAGE).data(Data.CURRENT, new Data()).initial(Page::empty);
    }

    /**
     * A page of lines.
     *
     * @param lines the lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Page(@NotNull List<String> lines) {

        /**
         * Returns an empty page.
         *
         * @return a page without lines
         */
        @NotNull
        public static Page empty() {
            return new Page(List.of());
        }
    }

    /**
     * The data versions of the page.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Data implements DataFixerBootstrap {

        /**
         * The current data version.
         */
        public static final DataVersion CURRENT = new DataVersion(1);

        /**
         * Creates the bootstrap.
         */
        public Data() {
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // The first data version has nothing to migrate.
        }
    }
}
