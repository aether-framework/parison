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
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link NpcAgents#CHARACTER_ADD} adds: a character or an archetype, with nothing set until it is changed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name      the document's name in the explorer
 * @param archetype {@code true} adds an archetype; absent or {@code false} a character
 * @param inherits  the id of the archetype the new document inherits from
 * @param key       the export key; absent derives one from the name
 * @param folder    the id of the folder to add it to; absent for the top level
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AddCharacter(
        @ToolField(value = "Name of the document in the explorer", maxLength = 200, example = "Mira the baker")
        @NotNull String name,
        @ToolField("true adds an archetype; absent or false adds a character") @NotNull Optional<Boolean> archetype,
        @ToolField("Id of the archetype the new document inherits from") @NotNull Optional<String> inherits,
        @ToolField(value = "Export key games find it by: lower case letters, digits and underscores; absent derives "
                + "one from the name", maxLength = 64, example = "mira_baker")
        @NotNull Optional<String> key,
        @ToolField("Id of the folder to add it to; absent for the top level") @NotNull Optional<String> folder) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AddCharacter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(archetype, "archetype");
        Objects.requireNonNull(inherits, "inherits");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(folder, "folder");
    }
}
