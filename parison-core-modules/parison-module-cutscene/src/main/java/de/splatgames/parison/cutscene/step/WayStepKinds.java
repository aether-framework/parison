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

package de.splatgames.parison.cutscene.step;

import static de.splatgames.parison.cutscene.step.StepWords.field;
import static de.splatgames.parison.cutscene.step.StepWords.words;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.step.Outcome;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The steps that hold others: what plays only if something holds, and what plays as a memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WayStepKinds {

    /**
     * Not instantiable.
     */
    private WayStepKinds() {
    }

    /**
     * Returns the kinds.
     *
     * @return the kinds, in the order in which a person is offered them
     */
    @NotNull
    @Unmodifiable
    static List<StepKind> all() {
        return List.of(when(), memory());
    }

    /**
     * Describes a condition.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind when() {
        return StepKind.of(CoreSteps.IF, words("Only if", "Nur wenn", "条件で分かれる"))
                .sentence(words("It depends on the world", "Es kommt auf die Welt an", "状況によって変わる"))
                .fields(FieldSchema.of(field("when", words("If", "Wenn", "条件"), StepWords.CONDITION).asMandatory()))
                .outcomes(asked -> List.of(
                        Outcome.of(If.THEN).titled(words("If so", "Wenn ja", "そうなら")).when(asked.when()),
                        Outcome.of(If.ELSE).titled(words("If not", "Wenn nicht", "そうでなければ"))
                                .when(new Condition.Not(asked.when()))));
    }

    /**
     * Describes a memory.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind memory() {
        return StepKind.of(CoreSteps.MEMORY, words("A memory", "Eine Erinnerung", "回想"))
                .sentence(words("A memory: {name}", "Eine Erinnerung: {name}", "回想：{name}"))
                .fields(FieldSchema.of(
                        field("name", words("Name", "Name", "名前"), FieldType.TEXT).withMaxLength(80),
                        field("world", words("What is different", "Was anders ist", "違うところ"), StepWords.WORLD),
                        field("map", words("Map", "Karte", "マップ"), FieldType.reference(MapApi.MAP)),
                        field("variant", words("Look of the map", "Aussehen der Karte", "マップの様子"), StepWords.VARIANT),
                        field("looks", words("How people look", "Wie Leute aussehen", "人物の見た目"), StepWords.LOOKS),
                        field("places", words("Where people stand", "Wo Leute stehen", "人物の場所"), StepWords.PLACES)))
                .outcomes(memory -> List.of(Outcome.of(Memory.INSIDE)
                        .titled(words("In the memory", "In der Erinnerung", "回想の中"))));
    }
}
