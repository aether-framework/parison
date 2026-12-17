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

package de.splatgames.parison.examples.tilemap;

import de.splatgames.parison.examples.release.IllustrationExamples;
import de.splatgames.parison.examples.release.ReleaseExamples;
import de.splatgames.parison.examples.template.FolderTemplateExamples;
import de.splatgames.parison.examples.work.WorkExamples;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import org.jetbrains.annotations.NotNull;

/**
 * An example map editor with two document types: maps, whose work is declared as named queues, and tilesets, which
 * report progress only and therefore get the default queues.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TilemapModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.cartography");

    /**
     * The document type of a map.
     */
    public static final DocumentType<TileMap> MAP = DocumentType.of(ID, "map", TileMap.class);

    /**
     * The document type of a tileset.
     */
    public static final DocumentType<Tileset> TILESET = DocumentType.of(ID, "tileset", Tileset.class);

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public TilemapModule() {
    }

    /**
     * Declares the module with its activities, the map with its queues, the tileset with its progress, and two
     * releases.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Tilemap")
                .icon("map");
        WorkExamples.declareActivities(module);
        WorkExamples.declareQueues(module);
        IllustrationExamples.declareIllustrations(module);
        IllustrationExamples.declareCover(module);
        FolderTemplateExamples.declareFolderTemplate(module);
        ReleaseExamples.declareScreenshot(module);
        ReleaseExamples.declareRelease(module);
        ReleaseExamples.declarePatchRelease(module);
        module.document(TILESET)
                .data(TilemapData.CURRENT, new TilemapData())
                .initial(Tileset::empty)
                .progress(Tileset::progress);
    }
}
