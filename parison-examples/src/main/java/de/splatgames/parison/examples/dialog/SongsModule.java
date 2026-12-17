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

package de.splatgames.parison.examples.dialog;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.DataFixers;
import org.jetbrains.annotations.NotNull;

/**
 * An example module that adds the node {@link Song} to conversations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SongsModule implements ParisonModule {

    /**
     * The module id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.songs");

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public SongsModule() {
    }

    /**
     * Declares the module, how its node is stored, and what it contributes to Dialogs.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Songs");
        // @start region="contributeSong"
        module.dependsOn(DialogApi.ID, "^0.1")
                .payload(Song.TYPE.payload(), Song.TYPE.version(), DataFixers.none(Song.TYPE.version()),
                        Song.TYPE.codec())
                .integration(DialogApi.ID, () -> dialogs -> dialogs.contribute(DialogApi.NODE_KINDS, Song.kind()));
        // @end
    }
}
