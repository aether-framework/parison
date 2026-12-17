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

package de.splatgames.parison.server.content.template.surveyor;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * A test module that ships three folder templates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SurveyorModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.surveyor");

    /**
     * Creates the module.
     */
    public SurveyorModule() {
    }

    /**
     * Declares the module with its templates.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Surveyor").displayName("de", "Vermesser");
        module.folderTemplate("by-region");
        module.folderTemplate("broken");
        module.folderTemplate("missing");
    }
}
