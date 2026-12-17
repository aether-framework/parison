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

package de.splatgames.parison.cutscene.text;

import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Says which texts a scene has: those its steps name, each under {@code step.<step id>.<name>}.
 *
 * <p>The id of a step stays the same for the whole life of the scene, wherever the step moves, so its words do too.
 * What cannot be judged now is kept: the texts of a step no switched-on module knows, and those of a step whose data
 * cannot be read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneTexts {

    /**
     * How the name of every text of a scene starts.
     */
    @NotNull
    static final String START = "step.";

    /**
     * Not instantiable.
     */
    private SceneTexts() {
    }

    /**
     * Returns the texts of a scene.
     *
     * @param scene      the scene
     * @param extensions what the modules of the project contribute
     * @return its texts in the order of its steps
     */
    @NotNull
    public static DocumentTexts of(@NotNull final Scene scene, @NotNull final Extensions extensions) {
        final KnownSteps kinds = KnownSteps.of(extensions);
        final DocumentTexts.Builder texts = DocumentTexts.builder();
        for (final SceneStep step : scene.steps()) {
            final String prefix = prefix(step.id());
            final Optional<StepKind> kind = step.payload().flatMap(kinds::reading);
            if (kind.isEmpty()) {
                texts.keep(prefix);
            } else {
                texts.within(prefix, own -> kind.get().texts(step.payload().orElseThrow())
                        .forEach(text -> own.slot(slot(scene, prefix, text))));
            }
        }
        return texts.build();
    }

    /**
     * Returns the start of the names of a step's texts.
     *
     * @param step the id of the step
     * @return the start, with its last dot
     */
    @NotNull
    private static String prefix(@NotNull final String step) {
        return START + step + ".";
    }

    /**
     * Returns what Translation shows beside a text.
     *
     * @param scene  the scene, for its cast
     * @param prefix the start of the step's texts
     * @param text   the text
     * @return the text's place, speaker, note and limit
     */
    @NotNull
    private static OwnedSlot slot(@NotNull final Scene scene, @NotNull final String prefix,
                                  @NotNull final TextSlot text) {
        OwnedSlot slot = OwnedSlot.of(prefix + text.name());
        final Optional<CharacterRef> speaker = text.speaker().flatMap(scene::cast)
                .flatMap(CastMember::participant).flatMap(Participant::character);
        if (speaker.isPresent()) {
            slot = slot.speaker(speaker.get().character());
        }
        if (text.context().isPresent()) {
            slot = slot.context(text.context().get());
        }
        if (text.maxLength().isPresent()) {
            slot = slot.maxLength(text.maxLength().getAsInt());
        }
        return slot;
    }
}
