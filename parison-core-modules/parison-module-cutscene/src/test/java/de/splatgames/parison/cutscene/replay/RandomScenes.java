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

package de.splatgames.parison.cutscene.replay;

import de.splatgames.parison.cutscene.api.scene.Scene;
import java.util.Random;
import org.jetbrains.annotations.NotNull;

/**
 * Makes scenes up for the tests of other packages, such as the export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RandomScenes {

    /**
     * Not instantiable.
     */
    private RandomScenes() {
    }

    /**
     * Makes a scene up, with steps of every core kind, nested answers and conditions.
     *
     * @param random  where the numbers come from
     * @param size    about how many steps it has
     * @param foreign whether steps of a module that is off occur
     * @return the scene
     */
    @NotNull
    public static Scene of(@NotNull final Random random, final int size, final boolean foreign) {
        return RandomScene.of(random, size, foreign);
    }
}
