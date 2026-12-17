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

import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.IntNode;

/**
 * A step with others inside: a coin decides which of them happen.
 *
 * @param winPercent how likely it is to win, from 0 to 100
 * @author Erik Pförtner
 * @since 0.1.0
 */
// @start region="coinToss"
public record CoinToss(int winPercent) {

    /**
     * How the step is stored.
     */
    @NotNull
    public static final StepType<CoinToss> TYPE =
            StepType.of(PayloadType.of(AcmeModule.ID, "coin-toss"), 1, CoinToss.class);

    /**
     * Returns what Parison shows and knows about the step.
     *
     * @return the kind of step
     */
    @NotNull
    public static StepKind kind() {
        return StepKind.of(TYPE, LocalizedText.of("Toss a coin", Map.of("de", "Münze werfen")))
                .sentence(LocalizedText.of("Won with {win_percent} %", Map.of("de", "Gewonnen mit {win_percent} %")))
                .fields(FieldSchema.of(Field.of("win_percent", LocalizedText.of("Chance to win"), FieldType.INT)
                        .withBounds(0, 100).withDefault(IntNode.valueOf(50))))
                .outcomes(toss -> List.of(
                        Outcome.of("won").titled(LocalizedText.of("Won", Map.of("de", "Gewonnen"))),
                        Outcome.of("lost").titled(LocalizedText.of("Lost", Map.of("de", "Verloren")))));
    }
}
// @end
