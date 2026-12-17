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

package de.splatgames.parison.npc.api.export;

import de.splatgames.parison.npc.api.reference.RigRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A rig an exported character is drawn on, with the size of its frames, so a format can refuse a rig its engine cannot
 * draw before anything is baked.
 *
 * <pre>{@code
 * for (ExportedRig rig : character.sheet().rigs()) {
 *     if (rig.frameWidth() != 48 || rig.frameHeight() != 48) {
 *         return Optional.of(FormatRefusal.of("The engine draws 48 x 48 frames", Map.of()).instead("sheet"));
 *     }
 * }
 * }</pre>
 *
 * @param rig         the rig
 * @param frameWidth  the width of one frame, in pixels; positive
 * @param frameHeight the height of one frame, in pixels; positive
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ExportedRig(@NotNull RigRef rig, int frameWidth, int frameHeight) {

    /**
     * Checks the rig.
     *
     * @param rig         the rig
     * @param frameWidth  the width of one frame, in pixels
     * @param frameHeight the height of one frame, in pixels
     * @throws NullPointerException     if {@code rig} is {@code null}
     * @throws IllegalArgumentException if a size is not positive
     */
    public ExportedRig {
        Objects.requireNonNull(rig, "rig");
        if (frameWidth < 1 || frameHeight < 1) {
            throw new IllegalArgumentException("a frame is at least 1 x 1 pixels, not " + frameWidth + " x "
                    + frameHeight);
        }
    }
}
