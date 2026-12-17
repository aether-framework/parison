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
import org.jetbrains.annotations.NotNull;

/**
 * What {@link NpcAgents#CHARACTER_ADD} added.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id      the new document's id
 * @param key     its export key
 * @param summary what was added, in words
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AddedCharacter(@ToolField("Id of the new document") @NotNull String id,
                             @ToolField("Its export key") @NotNull String key,
                             @ToolField("What was added, in words") @NotNull String summary) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AddedCharacter {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(summary, "summary");
    }
}
