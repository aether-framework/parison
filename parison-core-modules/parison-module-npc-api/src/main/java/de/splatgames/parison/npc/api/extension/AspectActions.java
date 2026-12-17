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
package de.splatgames.parison.npc.api.extension;

import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.npc.api.NpcApi;
import org.jetbrains.annotations.NotNull;

/**
 * The actions the characters module offers to modules that keep aspects on characters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CharacterAspect
 */
public final class AspectActions {

    /**
     * Sets, replaces or removes the calling module's own aspect on one character or archetype.
     *
     * <p>A module's agent tool or action runs it through {@code call.actions()} to change what the module keeps on a
     * character; a module may run it when it depends on the characters module. The change is a compare-and-set
     * against the aspect the module read, applied with the edits of the calling tool or action, under the person's
     * rights and the project's rules:
     *
     * {@snippet lang=java id=changeAspect :
     * final ShopAgent.OpenShop input = call.input();
     * final ProjectDocument<CharacterContent> character = call.find(NpcApi.CHARACTER,
     *         DocumentRef.of(input.character())).orElseThrow(() -> new ToolFailure("There is no such character."));
     * final Optional<ContributedPayload> stored = ContributedPayload.find(character.content().aspects(),
     *         ShopsModule.SHOP);
     * final Shop before = stored.flatMap(payload -> payload.read(ShopData.CURRENT, Shop.CODEC))
     *         .orElse(new Shop(false, List.of()));
     * final ContributedPayload after = ContributedPayload.of(ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC,
     *         new Shop(input.open(), before.wares()));
     * if (!(call instanceof final ActionCall<?> actions)) {
     *     throw new ToolFailure("The shop can only be changed where actions run.");
     * }
     * try {
     *     final AspectSet set = actions.actions().run(AspectActions.SET,
     *             SetAspect.replacing(input.character(), stored.orElse(null), after));
     *     return ToolResult.of(new ShopAgent.ShopOpened(set.changed()), call.edits());
     * } catch (final ActionFailure refused) {
     *     throw new ToolFailure(refused.getMessage());
     * }
     * }
     *
     * <p>The action refuses, and nothing is changed, when it is not run by a module, when the aspect's payload type
     * belongs to another module than the one that runs it, when the character or archetype is not there, or when its
     * aspect is no longer the one the module read. A change to an inherited aspect writes the character's own aspect,
     * which from then on overrides the archetype's.
     */
    @NotNull
    public static final ActionRef<SetAspect, AspectSet> SET = ActionRef.of(NpcApi.ID, "aspect_set", 1,
            SetAspect.class, AspectSet.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private AspectActions() {
    }
}
