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

package de.splatgames.parison.server.content.document.voice;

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
import org.jetbrains.annotations.NotNull;

/**
 * A voice recording test module: its scripts are recorded in the project's languages, its cue sheets have no
 * languages at all.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class VoiceModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.voice");

    /**
     * The script document type, which works in languages.
     */
    public static final DocumentType<VoiceScript> SCRIPT = DocumentType.of(ID, "script", VoiceScript.class);

    /**
     * The cue sheet document type, which has no languages.
     */
    public static final DocumentType<VoiceScript> CUES = DocumentType.of(ID, "cues", VoiceScript.class);

    /**
     * Creates the module.
     */
    public VoiceModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Voice");
        module.activity("record-voice").displayName("Record voice lines").perLanguage();
        module.document(SCRIPT).data(Data.CURRENT, new Data()).initial(VoiceScript::empty)
                .languages(VoiceScript::recorded, VoiceScript::recordedIn)
                .uniqueKeys("take", VoiceScript::takes);
        module.document(CUES).data(Data.CURRENT, new Data()).initial(VoiceScript::empty);
    }

    /**
     * The data versions of the test module: one schema, no fixes.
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
         * Registers the schema of version 1.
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
