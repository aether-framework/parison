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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What {@link NpcAgents#CHARACTER_CHANGE} changed, in words: one sentence per change, saying for every inherited value
 * that the character now has its own.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id      the changed document's id
 * @param changes one sentence per change
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ChangedCharacter(@ToolField("Id of the changed document") @NotNull String id,
                               @ToolField("One sentence per change") @NotNull @Unmodifiable List<String> changes) {

    /**
     * Validates the components and copies the sentences.
     *
     * @throws NullPointerException if a component or a sentence is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ChangedCharacter {
        Objects.requireNonNull(id, "id");
        changes = List.copyOf(changes);
    }
}
