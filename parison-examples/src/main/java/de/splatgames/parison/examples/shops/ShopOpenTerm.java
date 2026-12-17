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
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.extension.ConditionTerm;
import de.splatgames.parison.world.api.extension.TermContext;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The condition term {@code acme.shops/open}: whether the shop of the character the condition is about is open. It
 * reads the shop resolved, so a character that inherits its shop from an archetype answers too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShopOpenTerm implements ConditionTerm {

    /**
     * Creates the term.
     */
    public ShopOpenTerm() {
        // No state: the term reads everything from the context.
    }

    /**
     * Returns the term's name.
     *
     * @return {@code open}
     */
    @NotNull
    @Override
    public String name() {
        return "open";
    }

    /**
     * Returns the term's title.
     *
     * @return "The shop is open"
     */
    @NotNull
    @Override
    public LocalizedText title() {
        return LocalizedText.of("The shop is open", Map.of("de", "Der Laden ist offen"));
    }

    /**
     * Decides whether the character's shop is open.
     *
     * @param context the condition's context
     * @return holds if the shop is open, fails if it is closed, unknown without a character, a shop or the characters
     *         service
     */
    // @start region="readAspectTerm"
    @NotNull
    @Override
    public Verdict evaluate(@NotNull final TermContext context) {
        final Optional<Shop> shop = context.subjectCharacter().map(CharacterRef::new)
                .flatMap(character -> context.services().find(NpcApi.CHARACTERS)
                        .flatMap(characters -> characters.aspect(character, ShopsModule.SHOP, ShopData.CURRENT,
                                Shop.CODEC)));
        if (shop.isEmpty()) {
            return Verdict.unknown(LocalizedText.of("The shop is not known"));
        }
        return shop.get().open() ? Verdict.holds(LocalizedText.of("The shop is open"))
                : Verdict.fails(LocalizedText.of("The shop is closed"));
    }
    // @end
}
