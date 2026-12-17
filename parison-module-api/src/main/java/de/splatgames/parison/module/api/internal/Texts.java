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

package de.splatgames.parison.module.api.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The recorded declarations of one text: the default and its translations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Texts {

    /**
     * The declared default texts; more than one is a problem.
     */
    @NotNull
    final List<String> defaults = new ArrayList<>();

    /**
     * The declared translations as tag and text, in declaration order.
     */
    @NotNull
    final List<Map.Entry<String, String>> translations = new ArrayList<>();

    /**
     * Creates an empty record.
     */
    Texts() {
    }

    /**
     * Tells whether nothing is declared.
     *
     * @return {@code true} if there is no default and no translation
     */
    boolean isEmpty() {
        return this.defaults.isEmpty() && this.translations.isEmpty();
    }
}
