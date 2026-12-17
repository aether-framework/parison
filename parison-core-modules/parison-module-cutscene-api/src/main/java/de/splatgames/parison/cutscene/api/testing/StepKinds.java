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

package de.splatgames.parison.cutscene.api.testing;

import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that a kind of step works with real steps.
 *
 * <p>What can be seen without a step, such as a form that does not fit the record, is checked when the kind is made.
 * The rest needs an example. One line in a test finds it:
 *
 * {@snippet lang=java id=checkStepKind :
 * StepKinds.check(GiveItem.kind(), GiveItem.TYPE.step(new GiveItem("mira", "apple", 2)));
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StepKinds {

    /**
     * Not instantiable.
     */
    private StepKinds() {
    }

    /**
     * Stores each example, reads it back and asks the kind for its texts, its changes and its outcomes.
     *
     * <p>The functions get the cast {@code mira}, {@code tom} and {@code player}, all on one map, in a world where
     * nothing has happened yet.
     *
     * @param kind     the kind
     * @param examples finished steps of the kind, at least one, made with
     *                 {@link de.splatgames.parison.cutscene.api.step.StepType#step(Object)}
     * @throws NullPointerException if an argument or an example is {@code null}
     * @throws AssertionError       if something is wrong; the message lists every mistake and what to do
     */
    public static void check(@NotNull final StepKind kind, @NotNull final ContributedPayload... examples) {
        Objects.requireNonNull(kind, "kind");
        final List<String> problems = new StepKindCheck(kind, List.of(examples)).problems();
        if (!problems.isEmpty()) {
            throw new AssertionError("The kind of step \"" + kind.type() + "\" does not work with its examples:\n- "
                    + String.join("\n- ", problems));
        }
    }
}
