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

import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that an export writes what its target names.
 *
 * <p>A target that names more than the format writes loses parts of people's scenes without a word. One line in a
 * test finds that:
 *
 * {@snippet lang=java id=checkSceneFormat :
 * SceneFormats.check(new AcmeSceneFormat(), List.of(GiveItem.kind(), CoinToss.kind()),
 *         GiveItem.TYPE.step(new GiveItem("mira", "apple", 2)), CoinToss.TYPE.step(new CoinToss(50)));
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneFormats {

    /**
     * Not instantiable.
     */
    private SceneFormats() {
    }

    /**
     * Checks the export of an engine that plays only the steps Parison brings.
     *
     * @param format the export
     * @throws NullPointerException if {@code format} is {@code null}
     * @throws AssertionError       if something is wrong; the message lists every mistake and what to do
     * @see #check(SceneFormat, List, ContributedPayload...)
     */
    public static void check(@NotNull final SceneFormat format) {
        check(format, List.of());
    }

    /**
     * Exports small scenes that differ in one thing the target names, and fails where the files are the same.
     *
     * <p>The check changes one field of an example at a time, so that every field has to be written, except those with
     * {@link de.splatgames.parison.module.api.field.Field#asNotExported()}. It puts steps into every outcome, and
     * checks the kinds as {@link StepKinds#check} does. Where it cannot think of another value for a field, it asks for
     * a second example.
     *
     * <p>The scenes play on a map with the cast {@code mira}, {@code tom} and {@code player}. The check also fails if
     * the format writes something the target says it leaves out, writes a scene in two ways, lets a scene through that
     * the target refuses, or throws.
     *
     * @param format   the export
     * @param kinds    the kinds of steps the target plays that Parison does not bring; others may be there too
     * @param examples one finished step or more of each of them, made with
     *                 {@link de.splatgames.parison.cutscene.api.step.StepType#step(Object)}
     * @throws NullPointerException if an argument or an example is {@code null}
     * @throws AssertionError       if something is wrong; the message lists every mistake and what to do
     */
    public static void check(@NotNull final SceneFormat format, @NotNull final List<StepKind> kinds,
                             @NotNull final ContributedPayload... examples) {
        Objects.requireNonNull(format, "format");
        final List<String> problems = new SceneFormatCheck(format, List.copyOf(kinds), List.of(examples)).problems();
        if (!problems.isEmpty()) {
            throw new AssertionError("The scene format \"" + format.name() + "\" and its target do not fit"
                    + " together:\n- " + String.join("\n- ", problems));
        }
    }
}
