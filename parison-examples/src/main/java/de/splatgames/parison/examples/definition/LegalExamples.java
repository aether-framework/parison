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

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for {@link de.splatgames.parison.module.api.legal.LegalSpec}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegalExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private LegalExamples() {
    }

    /**
     * Declares the license, copyright, a bundled library, a trademark and a notice of a module.
     *
     * @param spec the specification passed to {@code define}
     */
    public static void declareLegal(@NotNull final ModuleSpec spec) {
        // @start region="declareLegal"
        spec.legal()
                .license("Apache-2.0")
                .copyright("2026 Example Software and Contributors")
                .licenseText("META-INF/LICENSE")
                .thirdParty("Some Lib", "1.4", "MIT", "META-INF/parison/legal/some-lib.txt")
                .trademark("Quest is a trademark of Example Software")
                .notice("Quest files are plain JSON.")
                .notice("de", "Quest-Dateien sind einfaches JSON.");
        // @end
    }
}
