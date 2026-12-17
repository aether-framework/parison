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

package de.splatgames.parison.examples.cutscene;

import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.IntNode;

/**
 * A step of a scene: a character hands an item to the player.
 *
 * <p>{@link AcmeModule} contributes it, {@link AcmeSceneFormat} writes it, and
 * {@link de.splatgames.parison.cutscene.api.testing.SceneFormats#check SceneFormats.check} tests both.
 *
 * @param who   the id of the cast member who gives it
 * @param item  the item's name in the game
 * @param count how many
 * @author Erik Pförtner
 * @since 0.1.0
 */
// @start region="giveItem"
public record GiveItem(@NotNull String who, @NotNull String item, int count) {

    /**
     * How the step is stored.
     */
    @NotNull
    public static final StepType<GiveItem> TYPE =
            StepType.of(PayloadType.of(AcmeModule.ID, "give-item"), 1, GiveItem.class);

    /**
     * Returns what Parison shows and knows about the step.
     *
     * @return the kind of step
     */
    @NotNull
    public static StepKind kind() {
        return StepKind.of(TYPE, LocalizedText.of("Give an item", Map.of("de", "Gegenstand geben")))
                .sentence(LocalizedText.of("{who} hands over {count} × {item}",
                        Map.of("de", "{who} gibt {count} × {item}")))
                .fields(FieldSchema.of(
                        Field.of("who", LocalizedText.of("Who gives it"), CutsceneFields.CAST_MEMBER).asMandatory(),
                        Field.of("item", LocalizedText.of("Item"), FieldType.TEXT).asMandatory(),
                        Field.of("count", LocalizedText.of("How many"), FieldType.INT)
                                .withDefault(IntNode.valueOf(1))))
                .length(StepLength.millis(1200))
                .changes(give -> List.of(SceneChange.world(Effect.fact(held(give.item()), Effect.Change.ADD,
                        new VariableValue.IntegerValue(give.count())))));
    }

    /**
     * Returns the fact "how many of an item the player has", which conditions can ask for.
     *
     * @param item the item's name
     * @return the fact
     */
    @NotNull
    public static FactKey held(@NotNull final String item) {
        return FactKey.count(AcmeModule.ID + ":item", item);
    }
}
// @end
