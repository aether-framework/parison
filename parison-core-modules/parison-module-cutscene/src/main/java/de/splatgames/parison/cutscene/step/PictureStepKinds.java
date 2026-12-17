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
import de.splatgames.parison.cutscene.api.step.CutsceneFields;
import de.splatgames.parison.cutscene.api.step.Flashes;
import de.splatgames.parison.cutscene.api.step.SceneChange;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepLength;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The steps that change the picture: the camera, what covers it, and the map it shows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PictureStepKinds {

    /**
     * Not instantiable.
     */
    private PictureStepKinds() {
    }

    /**
     * Returns the kinds.
     *
     * @return the kinds, in the order in which a person is offered them
     */
    @NotNull
    @Unmodifiable
    static List<StepKind> all() {
        return List.of(camera(), fade(), flash(), shake(), bars(), goToMap());
    }

    /**
     * Describes a move of the camera.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind camera() {
        return StepKind.of(CoreSteps.CAMERA, words("Move the camera", "Kamera bewegen", "カメラを動かす"))
                .sentence(words("The camera moves", "Die Kamera bewegt sich", "カメラが動く"))
                .fields(FieldSchema.of(
                        field("to", words("To (empty: back to the player)", "Wohin (leer: zurück zum Spieler)",
                                "行き先（空欄はプレイヤー）"), CutsceneFields.SPOT),
                        field("zoom", words("Zoom", "Zoom", "ズーム"), FieldType.FLOAT).withBounds(0.1, 16)))
                .length(StepLength.millis(1_000))
                .changesNothing();
    }

    /**
     * Describes a fade.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind fade() {
        return StepKind.of(CoreSteps.FADE, words("Fade", "Überblenden", "フェード"))
                .sentence(words("The picture fades", "Das Bild blendet über", "画面がフェードする"))
                .fields(FieldSchema.of(
                        field("covers", words("Away (off: back)", "Weg (aus: wieder da)", "隠す（オフで戻す）"), FieldType.BOOL)
                                .withDefault(JsonNodeFactory.instance.booleanNode(true)),
                        field("color", words("Color", "Farbe", "色"), FieldType.COLOR)))
                .length(StepLength.millis(1_000))
                .flashes(fade -> Flashes.changes(1, 1).between(fade.color().orElse("#000000")))
                .changesNothing();
    }

    /**
     * Describes a flash.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind flash() {
        return StepKind.of(CoreSteps.FLASH, words("Flash", "Aufblitzen", "フラッシュ"))
                .sentence(words("The picture flashes", "Das Bild blitzt auf", "画面が光る"))
                .fields(FieldSchema.of(
                        field("color", words("Color", "Farbe", "色"), FieldType.COLOR),
                        field("strength", words("Strength", "Stärke", "強さ"), FieldType.FLOAT).withBounds(0, 1)
                                .withDefault(JsonNodeFactory.instance.numberNode(0.5)),
                        field("times", words("How often", "Wie oft", "回数"), FieldType.INT).withBounds(1, 20)
                                .withDefault(JsonNodeFactory.instance.numberNode(1))))
                .length(StepLength.millis(300))
                .flashes(flash -> Flashes.times(flash.times(), flash.strength())
                        .between(flash.color().orElse("#ffffff")))
                .changesNothing();
    }

    /**
     * Describes a shake.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind shake() {
        return StepKind.of(CoreSteps.SHAKE, words("Shake", "Wackeln", "揺らす"))
                .sentence(words("The picture shakes", "Das Bild wackelt", "画面が揺れる"))
                .fields(FieldSchema.of(field("strength", words("Strength", "Stärke", "強さ"), FieldType.FLOAT)
                        .withUnit("px").withBounds(0, 100)
                        .withDefault(JsonNodeFactory.instance.numberNode(4))))
                .length(StepLength.millis(500))
                .changesNothing();
    }

    /**
     * Describes the black bars.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind bars() {
        return StepKind.of(CoreSteps.BARS, words("Black bars", "Schwarze Balken", "黒帯"))
                .sentence(words("The black bars come or go", "Die schwarzen Balken kommen oder gehen", "黒帯が出入りする"))
                .fields(FieldSchema.of(field("shown", words("There", "Da", "表示"), FieldType.BOOL)
                        .withDefault(JsonNodeFactory.instance.booleanNode(true))))
                .length(StepLength.millis(400))
                .changesNothing();
    }

    /**
     * Describes going on at another map.
     *
     * @return the kind
     */
    @NotNull
    private static StepKind goToMap() {
        return StepKind.of(CoreSteps.GO_TO_MAP, words("Go to another map", "Auf eine andere Karte wechseln", "別のマップへ"))
                .sentence(words("The scene goes on at another map", "Die Szene geht auf einer anderen Karte weiter",
                        "シーンが別のマップへ移る"))
                .fields(FieldSchema.of(field("map", words("Map", "Karte", "マップ"), FieldType.reference(MapApi.MAP))
                        .asMandatory()))
                .changes(go -> List.of(SceneChange.map(go.map())));
    }
}
