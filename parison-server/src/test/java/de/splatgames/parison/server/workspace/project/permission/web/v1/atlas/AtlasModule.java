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


package de.splatgames.parison.server.workspace.project.permission.web.v1.atlas;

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
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * A module of maps whose changes are scoped by language and by region, for the tests of the scope listing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AtlasModule implements ParisonModule {

    /**
     * The module's id.
     */
    public static final ModuleId ID = ModuleId.of("acme.atlas");

    /**
     * The module's one document type.
     */
    public static final DocumentType<Chart> CHARTS = DocumentType.of(ID, "chart", Chart.class);

    /**
     * The language scope: the project's languages, each named by its tag in capitals.
     */
    public static final ScopeRef LANGUAGE = ScopeRef.of(ID, "language");

    /**
     * The region scope: two fixed regions.
     */
    public static final ScopeRef REGION = ScopeRef.of(ID, "region");

    /**
     * A scope whose listing fails.
     */
    public static final ScopeRef BROKEN = ScopeRef.of(ID, "broken");

    /**
     * Creates the module.
     */
    public AtlasModule() {
        // Nothing to initialize.
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Atlas");
        module.document(CHARTS).data(new DataVersion(1), new Data()).initial(() -> new Chart(""))
                .scopes(target -> ScopeTouch.none());
        module.scope(LANGUAGE).title("Language").values(context -> context.languages().languages().stream()
                .map(language -> new ScopeValue(language, language.toUpperCase(Locale.ROOT))).toList());
        module.scope(REGION).title("Region").values(context -> List.of(new ScopeValue("north", "The North"),
                new ScopeValue("south", "The South")));
        module.scope(BROKEN).title("Broken").values(context -> {
            throw new IllegalStateException("this listing always fails");
        });
    }

    /**
     * A chart.
     *
     * @param title the chart's title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Chart(@NotNull String title) {
    }

    /**
     * The module's one data version.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Data implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Data() {
            // Nothing to initialize.
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // One version, nothing to fix.
        }
    }
}
