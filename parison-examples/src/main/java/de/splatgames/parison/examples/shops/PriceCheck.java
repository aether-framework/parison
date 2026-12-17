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

import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.extension.CharacterCheck;
import org.jetbrains.annotations.NotNull;

/**
 * Reports a ware of a character's own shop that costs less than nothing. A shop an archetype passes on is checked on
 * the archetype, which the characters module checks like a character.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PriceCheck implements CharacterCheck {

    /**
     * Creates the check.
     */
    public PriceCheck() {
        // No state: the check reads only the document.
    }

    /**
     * Reports each ware with a negative price, placed at the character's aspects.
     *
     * @param character the character or archetype, as stored
     * @param context   receives the problems
     */
    // @start region="aspectCheck"
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> character, @NotNull final CheckContext context) {
        ContributedPayload.find(character.content().aspects(), ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC)
                .ifPresent(shop -> shop.wares().stream().filter(ware -> ware.price() < 0)
                        .forEach(ware -> context.report(Problem.error("negative-price",
                                new Place(DocumentRef.of(character.id()), DocumentPath.ROOT.property("aspects")),
                                ware.item() + " costs less than nothing in the shop of " + character.name()
                                        + "."))));
    }
    // @end
}
