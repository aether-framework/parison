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

package de.splatgames.parison.examples.definition;

import static de.splatgames.parison.examples.tilemap.TilemapModule.MAP;
import static de.splatgames.parison.examples.tilemap.TilemapModule.TILESET;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.release.ReleaseEntrySpec;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for live demos named from Java: {@link ActivitySpec#demo(String)} and {@link ReleaseEntrySpec#demo(String)}.
 *
 * <p>The demos themselves are browser code, contributed to {@code shell/demo@1}; these declarations only name them
 * beside the illustration that stays their fallback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DemoExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private DemoExamples() {
    }

    /**
     * Declares painting maps with its illustration and the live demo that plays in its place.
     *
     * @param module the specification to declare into; it must declare the map and the tileset, and no activity
     *               {@code paint-maps} or illustration {@code paint-maps}
     */
    public static void demoActivity(@NotNull final ModuleSpec module) {
        module.illustration("paint-maps")
                .pointTo("brush")
                .click()
                .layerIn("painted-tiles")
                .still()
                .hold(1200);
        // @start region="demoActivity"
        module.activity("paint-maps")
                .displayName("Paint maps")
                .areas(MAP, TILESET)
                .illustration("paint-maps")
                .demo("paint-a-tile");
        // @end
    }

    /**
     * Declares a release whose highlight plays a live demo of the bucket fill.
     *
     * @param module the specification to declare into; it must declare the activity and the illustration
     *               {@code paint-maps}, and a version of at least 1.1.0
     */
    public static void demoHighlight(@NotNull final ModuleSpec module) {
        // @start region="demoHighlight"
        module.release("1.1.0")
                .highlight("fill-area")
                    .title("Fill an area with one tile")
                    .text("Choose the bucket and click a tile; every connected tile like it takes the new one.")
                    .illustration("paint-maps")
                    .demo("fill-area")
                    .forActivities("paint-maps");
        // @end
    }
}
