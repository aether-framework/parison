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
package de.splatgames.parison.dialog.texts;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.document.DialogDocuments;
import de.splatgames.parison.dialog.play.KnownNodes;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.TextOwner;
import org.jetbrains.annotations.NotNull;

/**
 * What the module contributes to Translation: the texts a conversation owns, so that their rows follow every change of
 * the conversation, whoever makes it.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DialogsOnTranslation implements ModuleIntegration {

    /**
     * Creates the integration; the module's declaration creates it in a lambda.
     */
    public DialogsOnTranslation() {
        // Stateless.
    }

    /**
     * Contributes the texts of a conversation.
     *
     * @param spec where the contribution goes
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        spec.contribute(TranslationApi.TEXT_OWNERS, TextOwner.of(DialogApi.TYPE,
                (dialog, extensions) -> DialogTexts.of(DialogDocuments.of(dialog), KnownNodes.of(extensions))));
    }

    /**
     * Names the integration.
     *
     * @return {@code DialogsOnTranslation}
     */
    @NotNull
    @Override
    public String toString() {
        return "DialogsOnTranslation";
    }
}
