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

import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.extension.AspectActions;
import de.splatgames.parison.npc.api.extension.AspectSet;
import de.splatgames.parison.npc.api.extension.SetAspect;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The agent tool that opens or closes a shop. It changes the shop through the characters module's action, which
 * checks that the shops module changes only its own aspect and that nobody changed the shop since the tool read it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShopTool {

    /**
     * Prevents instantiation; the class only holds the tool's code.
     */
    private ShopTool() {
    }

    /**
     * Opens or closes the shop of a character, adding a closed shop without wares first if it has none.
     *
     * @param call the tool call
     * @return whether the shop changed, with the edits of the change
     * @throws ToolFailure if there is no such character, or the characters module refuses the change
     */
    @NotNull
    static ToolResult<ShopAgent.ShopOpened> open(@NotNull final ToolCall<ShopAgent.OpenShop> call)
            throws ToolFailure {
        // @start region="changeAspect"
        final ShopAgent.OpenShop input = call.input();
        final ProjectDocument<CharacterContent> character = call.find(NpcApi.CHARACTER,
                DocumentRef.of(input.character())).orElseThrow(() -> new ToolFailure("There is no such character."));
        final Optional<ContributedPayload> stored = ContributedPayload.find(character.content().aspects(),
                ShopsModule.SHOP);
        final Shop before = stored.flatMap(payload -> payload.read(ShopData.CURRENT, Shop.CODEC))
                .orElse(new Shop(false, List.of()));
        final ContributedPayload after = ContributedPayload.of(ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC,
                new Shop(input.open(), before.wares()));
        if (!(call instanceof final ActionCall<?> actions)) {
            throw new ToolFailure("The shop can only be changed where actions run.");
        }
        try {
            final AspectSet set = actions.actions().run(AspectActions.SET,
                    SetAspect.replacing(input.character(), stored.orElse(null), after));
            return ToolResult.of(new ShopAgent.ShopOpened(set.changed()), call.edits());
        } catch (final ActionFailure refused) {
            throw new ToolFailure(refused.getMessage());
        }
        // @end
    }
}
