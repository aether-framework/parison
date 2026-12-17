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

import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.npc.api.character.CharacterContent;

/**
 * A check of characters a module contributes, such as an engine's limit on sprite sizes; it reports its findings as
 * diagnostics of the character.
 *
 * <p>The characters module runs the contributed checks inside its own check of every character and archetype, so
 * each runs after every stored change of one. The document's content is the stored one, not resolved: its
 * {@link CharacterContent#aspects()} are the character's own, and an aspect it inherits from an archetype is not in
 * them. A check of a module's own aspect reads it there, and the archetype that passes an aspect on is checked as a
 * document of its own; a check that needs the aspect a character inherits reads it resolved through
 * {@link de.splatgames.parison.npc.api.Characters#aspect(de.splatgames.parison.npc.api.reference.CharacterRef,
 * de.splatgames.parison.module.api.payload.PayloadType)} of {@link de.splatgames.parison.npc.api.NpcApi#CHARACTERS}.
 * An aspect is placed at the path {@code /aspects}: the aspects are one value of the document, never entered by a
 * path. A check of the shop module's prices:
 *
 * {@snippet lang=java id=aspectCheck :
 * @Override
 * public void check(@NotNull final ProjectDocument<CharacterContent> character, @NotNull final CheckContext context) {
 *     ContributedPayload.find(character.content().aspects(), ShopsModule.SHOP, ShopData.CURRENT, Shop.CODEC)
 *             .ifPresent(shop -> shop.wares().stream().filter(ware -> ware.price() < 0)
 *                     .forEach(ware -> context.report(Problem.error("negative-price",
 *                             new Place(DocumentRef.of(character.id()), DocumentPath.ROOT.property("aspects")),
 *                             ware.item() + " costs less than nothing in the shop of " + character.name()
 *                                     + "."))));
 * }
 * }
 *
 * <p>A module tests its check with {@link de.splatgames.parison.module.api.check.CheckContext#of(
 * de.splatgames.parison.module.api.format.ProjectDocuments, java.util.function.Consumer)}.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.npc.api.NpcApi#CHECKS
 */
public interface CharacterCheck extends DocumentCheck<CharacterContent> {
}
