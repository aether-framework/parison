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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.tool.ToolIntent;
import org.jetbrains.annotations.NotNull;

/**
 * An example module that keeps a shop on characters. It requires the characters module, whose aspect, check and
 * export view it contributes to, and works with the world module when that is installed, to which it contributes a
 * condition term.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShopsModule implements ParisonModule {

    /**
     * The module id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.shops");

    /**
     * The shop on a character: a {@link Shop}.
     */
    @NotNull
    public static final PayloadType SHOP = PayloadType.of(ID, "shop");

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public ShopsModule() {
        // Nothing to set up: the declaration happens in define.
    }

    /**
     * Declares the module: the shop payload with its codec, so references inside it would be tracked, the two
     * integrations and the agent tool.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Shops");
        // @start region="declareAspectPayload"
        module.payload(SHOP, ShopData.CURRENT, new ShopData(), Shop.CODEC);
        final ModuleId characters = ModuleId.of("core.npc");
        module.dependsOn(characters, "^0.1")
                .integration(characters, () -> new ShopsCharacters());
        final ModuleId world = ModuleId.of("core.world");
        module.optionalDependency(world, "^0.1")
                .integration(world, () -> new ShopsWorld());
        // @end
        module.tool(ShopAgent.OPEN, call -> ShopTool.open(call))
                .title("Open or close a shop")
                .description("Opens or closes the shop a character keeps; the shop's wares stay as they are.")
                .intent(ToolIntent.CHANGE);
    }
}
