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
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The steps that start and end what is heard.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SoundStepKinds {

    /**
     * Not instantiable.
     */
    private SoundStepKinds() {
    }

    /**
     * Returns the kinds.
     *
     * @return the kinds, in the order in which a person is offered them
     */
    @NotNull
    @Unmodifiable
    static List<StepKind> all() {
        return List.of(start(), fade(), stop());
    }

    /**
     * Describes the start of a sound.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind start() {
        return StepKind.of(CoreSteps.SOUND_START, words("Play a sound", "Klang abspielen", "音を鳴らす"))
                .sentence(words("A sound plays on {channel}", "Auf {channel} spielt ein Klang", "{channel}で音が鳴る"))
                .fields(FieldSchema.of(
                        field("file", words("Sound", "Klang", "音"), FieldType.FILE).asMandatory(),
                        field("channel", words("Channel", "Kanal", "チャンネル"), FieldType.TEXT).withMaxLength(40)
                                .withDefault(JsonNodeFactory.instance.stringNode("music")),
                        field("loops", words("Again and again", "Immer wieder", "繰り返す"), FieldType.BOOL)
                                .withDefault(JsonNodeFactory.instance.booleanNode(false)),
                        field("fade", words("Fades in over", "Wird lauter über", "フェードイン"), FieldType.INT)
                                .withUnit("ms").withBounds(0, StepWords.LONGEST),
                        field("volume", words("Volume", "Lautstärke", "音量"), FieldType.FLOAT).withBounds(0, 1)))
                .length(StepLength.field("fade"))
                .changesNothing();
    }

    /**
     * Describes a change of the volume.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind fade() {
        return StepKind.of(CoreSteps.SOUND_FADE, words("Make a sound louder or quieter",
                        "Klang lauter oder leiser machen", "音量を変える"))
                .sentence(words("The sound on {channel} changes", "Der Klang auf {channel} ändert sich",
                        "{channel}の音量が変わる"))
                .fields(FieldSchema.of(
                        field("channel", words("Channel", "Kanal", "チャンネル"), FieldType.TEXT).withMaxLength(40)
                                .withDefault(JsonNodeFactory.instance.stringNode("music")),
                        field("to", words("New volume", "Neue Lautstärke", "新しい音量"), FieldType.FLOAT).withBounds(0, 1)
                                .withDefault(JsonNodeFactory.instance.numberNode(0)),
                        field("over", words("Over", "Über", "時間"), FieldType.INT).withUnit("ms")
                                .withBounds(0, StepWords.LONGEST)
                                .withDefault(JsonNodeFactory.instance.numberNode(1_000))))
                .length(StepLength.field("over"))
                .changesNothing();
    }

    /**
     * Describes the end of a sound.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind stop() {
        return StepKind.of(CoreSteps.SOUND_STOP, words("Stop a sound", "Klang beenden", "音を止める"))
                .sentence(words("{channel} falls silent", "{channel} verstummt", "{channel}が止まる"))
                .fields(FieldSchema.of(field("channel", words("Channel", "Kanal", "チャンネル"), FieldType.TEXT)
                        .withMaxLength(40).withDefault(JsonNodeFactory.instance.stringNode("music"))))
                .changesNothing();
    }
}
