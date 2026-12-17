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

package de.splatgames.parison.examples.shops;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.extension.CharacterAspect;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The integration of the shops module with the characters module: the shop aspect with its form, the price check and
 * the shop list format of the export view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShopsCharacters implements ModuleIntegration {

    /**
     * Creates the integration; the shops module's supplier calls it once the characters module loaded.
     */
    public ShopsCharacters() {
        // No state: define contributes everything.
    }

    /**
     * Contributes the aspect, the check and the view format.
     *
     * @param spec the specification to contribute into
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        // @start region="contributeAspect"
        spec.contribute(NpcApi.ASPECTS, CharacterAspect.of(ShopsModule.SHOP, ShopData.CURRENT,
                        LocalizedText.of("Shop", Map.of("de", "Laden")))
                .withSchema(FieldSchema.of(
                        Field.of("open", LocalizedText.of("Open"), FieldType.BOOL),
                        Field.of("wares", LocalizedText.of("Wares"), FieldType.listOf(FieldType.group(
                                Field.of("item", LocalizedText.of("Item"), FieldType.TEXT),
                                Field.of("price", LocalizedText.of("Price"), FieldType.INT)))))));
        // @end
        spec.contribute(NpcApi.CHECKS, new PriceCheck());
        spec.contributeViewFormat(NpcApi.EXPORT_VIEW, "^1", new ShopListFormat());
    }
}
