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


package de.splatgames.parison.npc.integration.map;

import de.splatgames.parison.map.api.MapProblem;
import de.splatgames.parison.map.api.extension.ObjectCheck;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.npc.api.placement.Placement;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Checks a placement object: it names exactly one character or archetype, by a document id.
 *
 * <p>Whether the named document exists is the reference checks' business; this check reports only an object
 * {@link Placement#read(MapObject)} cannot read, so a map never shows a figure without telling why.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlacementCheck implements ObjectCheck {

    /**
     * The problem's code for a placement that names nobody.
     */
    @NotNull
    static final String NOBODY = "placement-names-nobody";

    /**
     * The problem's code for a placement that names a character and an archetype.
     */
    @NotNull
    static final String BOTH = "placement-names-both";

    /**
     * The problem's code for a placement whose document id is malformed.
     */
    @NotNull
    static final String MALFORMED = "placement-malformed";

    /**
     * Creates the check.
     */
    PlacementCheck() {
        // Stateless.
    }

    /**
     * Checks one placement object.
     *
     * @param object the object
     * @param map    the map it is on; not read
     * @return one problem when the placement cannot be read, else none
     */
    @NotNull
    @Override
    public List<MapProblem> check(@NotNull final MapObject object, @NotNull final TileMap map) {
        Objects.requireNonNull(object, "object");
        if (Placement.read(object).isPresent()) {
            return List.of();
        }
        final boolean character = named(object, Placement.CHARACTER);
        final boolean archetype = named(object, Placement.ARCHETYPE);
        if (character && archetype) {
            return List.of(MapProblem.of(MapProblem.Severity.ERROR, BOTH, NpcOnMaps.text(
                    "This placement names a character and an archetype; keep one.",
                    "Diese Platzierung nennt eine Figur und eine Vorlage; behalte eine davon.",
                    "この配置はキャラクターとテンプレートの両方を指しています。どちらか一方にしてください。")));
        }
        if (!character && !archetype) {
            return List.of(MapProblem.of(MapProblem.Severity.WARNING, NOBODY, NpcOnMaps.text(
                    "This placement does not say who stands here yet.",
                    "Diese Platzierung sagt noch nicht, wer hier steht.",
                    "この配置にはまだ誰が立つかが決まっていません。")));
        }
        return List.of(MapProblem.of(MapProblem.Severity.ERROR, MALFORMED, NpcOnMaps.text(
                "This placement points at something that is no character; choose the character again.",
                "Diese Platzierung zeigt auf etwas, das keine Figur ist; wähle die Figur neu.",
                "この配置はキャラクター以外を指しています。キャラクターを選び直してください。")));
    }

    /**
     * Returns whether a property holds text other than blanks.
     *
     * @param object the object
     * @param name   the property's name
     * @return whether it names something
     */
    private static boolean named(@NotNull final MapObject object, @NotNull final String name) {
        return object.properties().stream().filter(property -> property.name().equals(name)).map(Property::value)
                .anyMatch(value -> !value.isBlank());
    }
}
