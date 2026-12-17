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

package de.splatgames.parison.examples.npc;

import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.examples.maps.api.SpawnKind;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The NPC spawn kind the example characters module contributes: it names the character a spawn point of its kind
 * places.
 *
 * <p>The kind is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NpcSpawnKind implements SpawnKind {

    /**
     * Creates the spawn kind.
     */
    NpcSpawnKind() {
    }

    /**
     * Returns the label of the kind.
     *
     * @return {@code NPC}
     */
    @NotNull
    @Override
    public String label() {
        return "NPC";
    }

    /**
     * Names the character of an NPC spawn point.
     *
     * @param spawn the spawn point
     * @return {@code npc=} and the spawn point's id in lower case, or {@code null} for spawn points of other kinds
     */
    @Nullable
    @Override
    public String describe(@NotNull final Spawn spawn) {
        return spawn.kind().equals("NPC") ? "npc=" + spawn.id().toLowerCase(Locale.ROOT) : null;
    }
}
