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


package de.splatgames.parison.npc.appearance;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the rig documents: the frames, animations, bodies, slots, parts, rules and palettes characters are
 * dressed from.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RigDocuments {

    /**
     * The width and height of a new rig's frames, in pixels.
     */
    static final int FRESH_FRAME = 48;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private RigDocuments() {
    }

    /**
     * Declares the rig and part reference kinds and the rig document.
     *
     * @param module the module's declaration
     */
    public static void define(@NotNull final ModuleSpec module) {
        module.referenceKind(NpcApi.RIG_KIND);
        module.referenceKind(NpcApi.PART_KIND);
        module.document(NpcApi.RIG)
                .displayName("Rig")
                .displayName("de", "Rig")
                .displayName("ja", "リグ")
                .description("The frames, bodies, slots and parts characters are dressed from")
                .description("de", "Die Frames, Körper, Slots und Teile, aus denen Figuren eingekleidet werden")
                .description("ja", "キャラクターを着せ替えるフレーム、体型、スロット、パーツ")
                .icon("shirt")
                .codec(RigContent.CODEC)
                .data(RigData.CURRENT, new RigData())
                .initial(RigDocuments::fresh)
                .check(new RigCheck());
    }

    /**
     * Makes the content of a new rig: square frames of {@value #FRESH_FRAME} pixels, one to a row, and nothing in
     * them yet. That is the frame the Glazz2D export takes, so a rig made with the defaults fits it; a person whose
     * game draws another size changes it under Frame.
     *
     * @return the content
     */
    @NotNull
    static RigContent fresh() {
        return new RigContent(FRESH_FRAME, FRESH_FRAME, List.of(), List.of(), List.of());
    }
}
