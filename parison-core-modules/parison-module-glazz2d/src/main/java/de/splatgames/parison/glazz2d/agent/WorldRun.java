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
package de.splatgames.parison.glazz2d.agent;

import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Runs the format "Glazz2D world" on a map for an agent, exactly as an export of the project runs it, and keeps the
 * result in memory for the answer.
 *
 * <p>The refusal is decided from the map's head first, so a map the engine cannot read is refused without reading
 * its cells and objects. Only a map the format writes is read whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorldRun {

    /**
     * Prevents instantiation; the class is a function.
     */
    private WorldRun() {
    }

    /**
     * Writes the world of a map, or tells why the format refuses it.
     *
     * @param source   the maps of the call
     * @param services the services of the call
     * @param id       the map's id
     * @return the files, or the refusal
     * @throws ToolFailure if the caller may read no map of the id, the map is too large to read whole, or the Map
     *                     module cannot write the map as TMX
     */
    @NotNull
    static Written write(@NotNull final MapSource source, @NotNull final Services services, @NotNull final String id)
            throws ToolFailure {
        final MapSource.OpenMap head = source.head(id);
        final Optional<FormatRefusal> refused = WorldExport.refusalOf(head.head());
        if (refused.isPresent()) {
            return new Written(head, refused.get(), null);
        }
        final ProjectDocument<TileMap> map = source.whole(id);
        final FormatContext context = FormatContext.of(Extensions.none(), source.documents(), services);
        try {
            return new Written(head, null, new WorldExport().write(map.content(), context));
        } catch (final FormatRefusedException refusal) {
            return new Written(head, refusal.refusal(), null);
        } catch (final IllegalStateException | IllegalArgumentException failure) {
            throw new ToolFailure("The Glazz2D world of the map " + id + " cannot be written: "
                    + failure.getMessage());
        }
    }

    /**
     * The outcome of writing a map's world: its files, or why the format refuses the map.
     *
     * @param map     the map's id, name and head
     * @param refusal why the format refuses the map, or {@code null} if it wrote it
     * @param files   the files, or {@code null} if the format refused the map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Written(@NotNull MapSource.OpenMap map, @Nullable FormatRefusal refusal, @Nullable FileSet files) {

        /**
         * Checks that the outcome is either files or a refusal.
         *
         * @param map     the map's id, name and head
         * @param refusal why the format refuses the map, or {@code null}
         * @param files   the files, or {@code null}
         */
        Written {
            Objects.requireNonNull(map, "map");
            if ((refusal == null) == (files == null)) {
                throw new IllegalArgumentException("A written world has files or a refusal, not both and not neither");
            }
        }
    }
}
