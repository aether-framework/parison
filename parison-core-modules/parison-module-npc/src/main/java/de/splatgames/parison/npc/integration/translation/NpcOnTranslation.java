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

import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What the characters module contributes to Translation: characters as speakers of dialogue lines.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcOnTranslation implements ModuleIntegration {

    /**
     * Creates the integration; the module's declaration creates it in a lambda.
     */
    public NpcOnTranslation() {
        // Stateless.
    }

    /**
     * Contributes the speakers.
     *
     * @param spec the integration's declaration
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        Objects.requireNonNull(spec, "spec");
        spec.contribute(TranslationApi.SPEAKERS, new CharacterSpeakers());
    }

    /**
     * Names the integration.
     *
     * @return {@code NpcOnTranslation}
     */
    @NotNull
    @Override
    public String toString() {
        return "NpcOnTranslation";
    }
}
