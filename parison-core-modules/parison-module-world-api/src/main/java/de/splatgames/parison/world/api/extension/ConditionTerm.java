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

package de.splatgames.parison.world.api.extension;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.world.api.condition.Verdict;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A kind of test a condition can make, contributed by a module: the season, the weather, a quest's state or a
 * character's affection.
 *
 * <p>A condition names a term as {@code <contributor's module id>/<name>}; see
 * {@link de.splatgames.parison.world.api.condition.Condition.Term}. The world evaluates the term with
 * {@link #evaluate(TermContext)} and combines the verdicts; a term that throws, returns {@code null}, or belongs to a
 * module that is not active counts as unknown, never as false.
 *
 * <p>A term is a small class with a name, a title and {@link #evaluate(TermContext)}. The term
 * {@code acme.shops/open} of a module that keeps shops on characters reads the shop of the character the condition
 * is about through the characters service:
 * {@snippet lang=java id=readAspectTerm :
 * @NotNull
 * @Override
 * public Verdict evaluate(@NotNull final TermContext context) {
 *     final Optional<Shop> shop = context.subjectCharacter().map(CharacterRef::new)
 *             .flatMap(character -> context.services().find(NpcApi.CHARACTERS)
 *                     .flatMap(characters -> characters.aspect(character, ShopsModule.SHOP, ShopData.CURRENT,
 *                             Shop.CODEC)));
 *     if (shop.isEmpty()) {
 *         return Verdict.unknown(LocalizedText.of("The shop is not known"));
 *     }
 *     return shop.get().open() ? Verdict.holds(LocalizedText.of("The shop is open"))
 *             : Verdict.fails(LocalizedText.of("The shop is closed"));
 * }
 * }
 *
 * <p>Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.world.api.WorldApi#CONDITION_TERMS
 */
public interface ConditionTerm {

    /**
     * Returns the term's name, unique among the contributor's terms.
     *
     * @return the name, valid by {@link de.splatgames.parison.module.api.extension.ExtensionPoint#isValidName(String)}
     */
    @NotNull
    String name();

    /**
     * Returns what people read for the term in the condition editor.
     *
     * @return the title
     */
    @NotNull
    LocalizedText title();

    /**
     * Returns the term's parameters, so the condition editor shows a form for them and a check finds wrong ones.
     *
     * <p>The default is a term without parameters.
     *
     * @return the parameters' schema
     */
    @NotNull
    default FieldSchema parameters() {
        return FieldSchema.of();
    }

    /**
     * Decides the term in a situation.
     *
     * <p>A term answers {@link de.splatgames.parison.world.api.condition.Truth#UNKNOWN} when it cannot tell: a
     * parameter is broken, or the situation or the scope does not say what it asks. It never answers false for
     * something it does not know.
     *
     * @param context the situation, the subject and the parameters
     * @return the verdict with its reason
     */
    @NotNull
    Verdict evaluate(@NotNull final TermContext context);

    /**
     * Finds faults in a term's parameters without a situation, beyond what {@link #parameters()} checks: a key the
     * calendar does not have, a flag that is not declared.
     *
     * <p>The default finds none.
     *
     * @param params   the parameters
     * @param settings the project's world settings
     * @return the faults in English, empty if none
     */
    @NotNull
    @Unmodifiable
    default List<String> problems(@NotNull final Map<String, JsonNode> params, @NotNull final WorldSettings settings) {
        return List.of();
    }
}
