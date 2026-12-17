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

package de.splatgames.parison.examples.release;

import static de.splatgames.parison.examples.dialogue.DialogueModule.CONVERSATION;
import static de.splatgames.parison.examples.tilemap.TilemapModule.MAP;
import static de.splatgames.parison.examples.tilemap.TilemapModule.TILESET;

import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationSpec;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for illustrations, scenes and activities done in the source language: {@link IllustrationSpec},
 * {@link ModuleSpec#illustration(String)}, {@link ModuleSpec#coverIllustration(String)},
 * {@link ActivitySpec#illustration(String)} and {@link ActivitySpec#inSourceLanguage()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IllustrationExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private IllustrationExamples() {
    }

    /**
     * Declares the map editor's illustrations: a scene of placing an object and a still picture of a sign.
     *
     * @param module the specification to declare into
     */
    public static void declareIllustrations(@NotNull final ModuleSpec module) {
        // @start region="declareIllustration"
        module.illustration("place-objects")
                .pointTo("spawn-tile")
                .click()
                .layerIn("spawn-point")
                .still()
                .hold(1500);
        module.illustration("letter-signs");
        // @end
    }

    /**
     * Declares the map editor's cover.
     *
     * @param module the specification to declare into
     */
    public static void declareCover(@NotNull final ModuleSpec module) {
        // @start region="declareCover"
        module.illustration("tilemap");
        module.coverIllustration("tilemap");
        // @end
    }

    /**
     * Declares an activity with a scene of its own.
     *
     * @param module the specification to declare into; it must declare the map and the tileset as well, and no
     *               activity {@code paint-maps}
     */
    public static void illustrateActivity(@NotNull final ModuleSpec module) {
        // @start region="illustrateActivity"
        module.illustration("paint-maps")
                .pointTo("brush")
                .click()
                .layerIn("painted-tiles")
                .hold(1200);
        module.activity("paint-maps")
                .displayName("Paint maps")
                .areas(MAP, TILESET)
                .illustration("paint-maps");
        // @end
    }

    /**
     * Declares the scene of keeping a cast of characters, as the example NPC module ships it with its picture: the
     * pointer goes to a line's empty speaker, the link to a character appears, and the open speaker turns into the
     * set one, which is the still frame.
     *
     * @param module the specification to declare into
     */
    public static void declareScene(@NotNull final ModuleSpec module) {
        // @start region="declareScene"
        module.illustration("keep-cast")
                .pointTo("speaker")
                .click()
                .layerIn("link")
                .swap("speaker-open", "speaker-set")
                .still()
                .hold(1800);
        // @end
    }

    /**
     * Declares the dialogue editor's writing, which is done in the source language.
     *
     * @param module the specification to declare into; it must declare the conversation as well
     */
    public static void declareSourceActivity(@NotNull final ModuleSpec module) {
        // @start region="declareSourceActivity"
        module.activity("write-dialogue")
                .displayName("Write dialogue")
                .displayName("de", "Dialoge schreiben")
                .description("Write what the characters say, in the game's source language")
                .areas(CONVERSATION)
                .inSourceLanguage();
        // @end
    }

    /**
     * Checks the map editor's illustrations against their files.
     *
     * @return the checked illustrations by name
     */
    @NotNull
    public static Map<String, Illustration> testIllustrations() {
        // @start region="testIllustrations"
        final Map<String, Illustration> illustrations = ModuleTester.of(TilemapModule.class).illustrations();
        // @end
        return illustrations;
    }
}
