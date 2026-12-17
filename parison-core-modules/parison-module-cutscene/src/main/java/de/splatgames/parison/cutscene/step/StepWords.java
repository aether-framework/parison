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

import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldType;
import java.util.Map;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What the descriptions of the steps share: texts in the three languages, and the fields only this module draws.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StepWords {

    /**
     * The longest a step may take, in milliseconds: ten minutes.
     */
    static final int LONGEST = 600_000;

    /**
     * An expression of the one who speaks, {@code {"cast": …, "expression": id}}.
     */
    @NotNull
    static final FieldType EXPRESSION = FieldType.custom(CutsceneApi.ID + "/expression");

    /**
     * The answers of a choice.
     */
    @NotNull
    static final FieldType ANSWERS = FieldType.custom(CutsceneApi.ID + "/answers");

    /**
     * What a step changes in the world.
     */
    @NotNull
    static final FieldType EFFECTS = FieldType.custom(CutsceneApi.ID + "/effects");

    /**
     * The four directions somebody can look in, as they are stored.
     */
    @NotNull
    static final FieldType FACING = FieldType.choice("NORTH", "EAST", "SOUTH", "WEST");

    /**
     * Something the one who acts can do: the key of an animation of their rig.
     */
    @NotNull
    static final FieldType ACTION = FieldType.custom(CutsceneApi.ID + "/action");

    /**
     * What has to hold.
     */
    @NotNull
    static final FieldType CONDITION = FieldType.custom(CutsceneApi.ID + "/condition");

    /**
     * What is different in the world.
     */
    @NotNull
    static final FieldType WORLD = FieldType.custom(CutsceneApi.ID + "/world");

    /**
     * The values of a map's variants, by the key of the dimension.
     */
    @NotNull
    static final FieldType VARIANT = FieldType.custom(CutsceneApi.ID + "/variant");

    /**
     * The looks of people, by the id of the cast member.
     */
    @NotNull
    static final FieldType LOOKS = FieldType.custom(CutsceneApi.ID + "/looks");

    /**
     * The spots of people, by the id of the cast member.
     */
    @NotNull
    static final FieldType PLACES = FieldType.custom(CutsceneApi.ID + "/places");

    /**
     * Not instantiable.
     */
    private StepWords() {
    }

    /**
     * Returns a text in the three languages.
     *
     * @param english  the text in English
     * @param german   the text in German
     * @param japanese the text in Japanese
     * @return the text
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static LocalizedText words(@NotNull final String english, @NotNull final String german,
                               @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * Returns a field of a step.
     *
     * @param id    the name of the value in the step's data
     * @param label what the form calls it
     * @param type  what it holds
     * @return the field, which may stay empty
     */
    @NotNull
    @Contract("_, _, _ -> new")
    static Field field(@NotNull final String id, @NotNull final LocalizedText label, @NotNull final FieldType type) {
        return Field.of(id, label, type);
    }
}
