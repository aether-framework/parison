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

import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A step of a scene that {@link AcmeTown} adds where Cutscenes is installed: the bell of the town rings.
 *
 * @param times how often
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RingBell(int times) {

    /**
     * How the step is stored.
     */
    @NotNull
    public static final StepType<RingBell> TYPE =
            StepType.of(PayloadType.of(AcmeTown.ID, "ring-bell"), 1, RingBell.class);

    /**
     * Returns what Parison shows and knows about the step.
     *
     * @return the kind of step
     */
    @NotNull
    public static StepKind kind() {
        return StepKind.of(TYPE, LocalizedText.of("Ring the bell", Map.of("de", "Glocke läuten")))
                .fields(FieldSchema.of(
                        Field.of("times", LocalizedText.of("How often"), FieldType.INT).asMandatory()))
                .changesNothing();
    }
}
