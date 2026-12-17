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

package de.splatgames.parison.world.map;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.world.api.WorldApi;
import de.splatgames.parison.world.term.Texts;
import org.jetbrains.annotations.NotNull;

/**
 * What the world adds to maps: the passage, a generic object that leads to another place, such as a door or a
 * staircase, so that schedules and routes can cross maps in any game.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldOnMaps implements ModuleIntegration {

    /**
     * The name of the passage kind.
     */
    @NotNull
    public static final String PASSAGE = "passage";

    /**
     * The passage's property that names where it leads.
     */
    @NotNull
    public static final String TARGET = "target";

    /**
     * The passage's property that says whether the way leads back as well.
     */
    @NotNull
    public static final String TWO_WAY = "two-way";

    /**
     * The passage kind: a location itself, with a required target location and whether it leads back.
     */
    @NotNull
    public static final ObjectKind PASSAGE_KIND = ObjectKind.builder(PASSAGE)
            .displayName(Texts.of("Passage", "Durchgang", "通路"))
            .icon("door-open")
            .location()
            .schema(PropertySchema.builder()
                    .location(TARGET).required()
                    .label(Texts.of("Leads to", "Führt zu", "行き先"))
                    .bool(TWO_WAY).defaultValue(true)
                    .label(Texts.of("Leads back", "Führt zurück", "戻れる"))
                    .description(Texts.of("On: people also walk the way back, from where it leads to here. The place"
                            + " it leads to needs no passage of its own.",
                            "An: Man geht den Weg auch zurück, von dort, wohin er führt, hierher. Der Ort, zu dem er"
                                    + " führt, braucht keinen eigenen Durchgang.",
                            "オン：行き先からここへも同じ道で戻れます。行き先に別の通路は要りません。"))
                    .build())
            .build();

    /**
     * How routes cross maps through passages: from a passage to the location its target names, and back when the
     * passage's own "leads back" switch, true unless set otherwise, says so.
     */
    @NotNull
    public static final PassageKind PASSAGE_ROUTES = new PassageKind(WorldApi.ID + ":" + PASSAGE, TARGET, true)
            .withTwoWayProperty(TWO_WAY);

    /**
     * Creates the integration; the platform creates it when the Map module is loaded.
     */
    public WorldOnMaps() {
        // Stateless.
    }

    /**
     * Contributes the passage kind and lets routes and walkers step through its objects to where they lead.
     *
     * @param spec the integration's specification
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        spec.contribute(MapApi.OBJECT_KINDS, PASSAGE_KIND);
        spec.contribute(MapApi.PASSAGES, PASSAGE_ROUTES);
    }
}
