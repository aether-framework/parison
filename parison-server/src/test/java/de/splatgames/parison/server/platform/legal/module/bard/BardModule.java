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

package de.splatgames.parison.server.platform.legal.module.bard;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import org.jetbrains.annotations.NotNull;

/**
 * A module that declares its own license text and three libraries: one with a UTF-8 text, one with an ISO-8859-1 text
 * and one whose text is missing from the jar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BardModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.bard");

    /**
     * Creates the module.
     */
    public BardModule() {
    }

    /**
     * Declares the module.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("2.0.0").requiresHost("^0.1").displayName("Bard");
        module.legal()
                .license("MIT")
                .licenseText(BardJar.LICENSE)
                .thirdParty("Lute", "1.4", "BSD-3-Clause", BardJar.LUTE)
                .thirdParty("Harp", "0.9", "MIT", BardJar.HARP)
                .thirdParty("Drum", "3.0", "MIT", "META-INF/legal/drum.txt");
    }
}
