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


package de.splatgames.parison.npc.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link NpcAgents#CHARACTERS_READ} lists: some characters and archetypes by id, or every one whose name or
 * export key contains a text.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param ids        the ids of the documents to read; empty to search
 * @param search     a text the name or the export key contains, case ignored; absent for every document
 * @param archetypes {@code true} lists archetypes only, {@code false} characters only, absent both
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadCharacters(
        @ToolField(value = "Ids of the characters or archetypes to read; empty to list or search", maxItems = 50)
        @NotNull @Unmodifiable List<String> ids,
        @ToolField(value = "Only documents whose name or export key contains this text, case ignored", maxLength = 200)
        @NotNull Optional<String> search,
        @ToolField("true lists archetypes only, false characters only; absent lists both")
        @NotNull Optional<Boolean> archetypes) {

    /**
     * The most documents one call returns.
     */
    public static final int LIMIT = 50;

    /**
     * Validates the components and copies the ids.
     *
     * @throws NullPointerException if a component or an id is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ReadCharacters {
        ids = List.copyOf(ids);
        Objects.requireNonNull(search, "search");
        Objects.requireNonNull(archetypes, "archetypes");
    }
}
