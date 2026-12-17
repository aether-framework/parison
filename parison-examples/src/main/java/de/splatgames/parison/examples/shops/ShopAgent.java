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

import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolRef;
import org.jetbrains.annotations.NotNull;

/**
 * The agent tool of the shops module and its records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShopAgent {

    /**
     * Opens or closes the shop of a character.
     */
    @NotNull
    public static final ToolRef<OpenShop, ShopOpened> OPEN = ToolRef.of(ShopsModule.ID, "shop_open", 1,
            OpenShop.class, ShopOpened.class);

    /**
     * Prevents instantiation; the class only holds the tool's reference and records.
     */
    private ShopAgent() {
    }

    /**
     * The input of {@link #OPEN}.
     *
     * @param character the character's document id
     * @param open      whether the shop is to sell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpenShop(@ToolField(value = "Id of the character", maxLength = 200) @NotNull String character,
                           @ToolField("Whether the shop sells") boolean open) {
    }

    /**
     * The output of {@link #OPEN}.
     *
     * @param changed whether the shop changed; {@code false} if it already was as asked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ShopOpened(@ToolField("Whether the shop changed") boolean changed) {
    }
}
