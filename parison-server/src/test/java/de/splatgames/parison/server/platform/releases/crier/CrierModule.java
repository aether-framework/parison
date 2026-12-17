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

package de.splatgames.parison.server.platform.releases.crier;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.release.ChangeKind;
import org.jetbrains.annotations.NotNull;

/**
 * A module without activities for the release tests: a feature release with a highlight for everyone who edits, and a
 * patch release after it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CrierModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.crier");

    /**
     * Creates the module.
     */
    public CrierModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("2.0.1").requiresHost("^0.1").displayName("Crier");
        module.release("2.0.1").entry(ChangeKind.FIXED, "quiet").text("The bell rings once.");
        module.release("2.0.0").highlight("cry").title("Cry louder").text("Announcements reach every room.");
    }
}
