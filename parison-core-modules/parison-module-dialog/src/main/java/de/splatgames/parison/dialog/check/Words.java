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
package de.splatgames.parison.dialog.check;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What a check says, in each language of the program: what is wrong, and what to do about it.
 *
 * @param en the English message
 * @param de the German message
 * @param ja the Japanese message
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Words(@NotNull String en, @NotNull String de, @NotNull String ja) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    Words {
        Objects.requireNonNull(en, "en");
        Objects.requireNonNull(de, "de");
        Objects.requireNonNull(ja, "ja");
    }
}
