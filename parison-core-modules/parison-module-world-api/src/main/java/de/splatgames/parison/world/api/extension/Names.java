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

package de.splatgames.parison.world.api.extension;

import de.splatgames.parison.module.api.extension.ExtensionPoint;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Checks the names of contributions to the world's extension points.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Names {

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private Names() {
    }

    /**
     * Checks a contribution's name.
     *
     * @param name the name
     * @param what what is named, for the message
     * @return the name
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is not valid
     */
    @NotNull
    static String require(@NotNull final String name, @NotNull final String what) {
        if (!ExtensionPoint.isValidName(Objects.requireNonNull(name, "name"))) {
            throw new IllegalArgumentException("The name of a " + what + " is lower-case letters, digits and "
                    + "single hyphens, starting with a letter, unlike \"" + name + "\"");
        }
        return name;
    }
}
