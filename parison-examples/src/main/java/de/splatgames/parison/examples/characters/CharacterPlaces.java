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

package de.splatgames.parison.examples.characters;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationQuery;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.format.FormatContext;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Examples of a module that keeps locations in its records and reads them through the {@code Maps} service.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterPlaces {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private CharacterPlaces() {
    }

    // @start region="locationRef"
    /**
     * Where a character stands during the day.
     *
     * @param character the character's name
     * @param morning   where the character stands in the morning
     * @param evening   where the character stands in the evening
     */
    public record Schedule(String character, LocationRef morning, LocationRef evening) {
        /**
         * The codec derived from the record components.
         */
        public static final Codec<Schedule> CODEC = RecordCodecs.derive(Schedule.class);
    }
    // @end

    /**
     * Lists the names of the NPC spots of the project's maps the exporting person may see.
     *
     * @param context the context of an export
     * @return the names, empty when the Map module is not there
     */
    @NotNull
    public static List<String> spotNames(@NotNull final FormatContext context) {
        // @start region="mapsService"
        final Optional<Maps> maps = context.services().find(MapApi.MAPS, "^1.1");
        final List<String> spots = maps.map(service -> service.locations(LocationQuery.all()
                        .withKinds("acme.npc:npc-spot")).stream().map(Location::name).toList())
                .orElse(List.of());
        // @end
        return spots;
    }
}
