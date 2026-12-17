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

import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * An export format of the characters' export view that writes the price list of each character's shop, one file per
 * character that keeps a shop, its own or the one it inherits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShopListFormat implements ViewFormat<ExportedCharacter> {

    /**
     * Creates the format.
     */
    public ShopListFormat() {
        // No state: the format only writes.
    }

    /**
     * Returns the format's name.
     *
     * @return {@code shop-list}
     */
    @NotNull
    @Override
    public String name() {
        return "shop-list";
    }

    /**
     * Returns the name users see.
     *
     * @return {@code Shop list}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Shop list";
    }

    /**
     * Writes the price list of the character's shop.
     *
     * @param character the character as the export view shows it
     * @return {@code <key>.shop.txt} with one {@code item=price} line per ware, or no file without a shop
     */
    // @start region="aspectViewFormat"
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedCharacter character) {
        return ContributedPayload.find(character.aspects(), ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC)
                .map(shop -> FileSet.builder().text(character.key() + ".shop.txt", shop.wares().stream()
                        .map(ware -> ware.item() + "=" + ware.price() + "\n").collect(Collectors.joining()))
                        .build())
                .orElse(FileSet.empty());
    }
    // @end
}
