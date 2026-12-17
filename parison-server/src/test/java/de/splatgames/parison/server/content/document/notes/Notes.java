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

package de.splatgames.parison.server.content.document.notes;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The content of a notes document in data version 2: the lines of the notes. Version 1 stored one text with line
 * breaks instead.
 *
 * @param lines the lines
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Notes(@NotNull List<String> lines) {

    /**
     * Returns notes without lines.
     *
     * @return empty notes
     */
    @NotNull
    public static Notes empty() {
        return new Notes(List.of());
    }
}
