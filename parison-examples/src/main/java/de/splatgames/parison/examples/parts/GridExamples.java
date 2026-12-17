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

package de.splatgames.parison.examples.parts;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.Stamped;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridRule;
import de.splatgames.parison.module.api.parts.object.ObjectRule;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.parts.object.ObjectStamp;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for grids and object sets stored in parts, and the rules of their live edits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GridExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private GridExamples() {
    }

    /**
     * Writes a grid into parts and reads it back.
     *
     * @return the grid read back
     */
    @NotNull
    public static Grid gridSplit() {
        // @start region="gridSplit"
        final Grid ground = new Grid();
        ground.set(3, 4, 17);
        ground.fill(0, 40, 64, 8, 2);
        final PartedContent.Builder<SceneHead> content = PartedContent.builder(new SceneHead("Harbor", 64, 48));
        ground.toParts(content, SceneParts.TILES, "ground");
        final Grid read = Grid.fromParts(content.build(), SceneParts.TILES, "ground");
        // @end
        return read;
    }

    /**
     * Writes an object set into parts and reads it back.
     *
     * @return the set read back
     */
    @NotNull
    public static ObjectSet<Pin> objectSetSplit() {
        // @start region="objectSetSplit"
        final ObjectSet<Pin> pins = new ObjectSet<>();
        pins.put(StableIds.next(), new Pin("Well", 140.0, 62.0));
        final PartedContent.Builder<SceneHead> content = PartedContent.builder(new SceneHead("Harbor", 64, 48));
        pins.toParts(content, SceneParts.PINS, "markers");
        final ObjectSet<Pin> read = ObjectSet.fromParts(content.build(), SceneParts.PINS, "markers");
        // @end
        return read;
    }

    /**
     * Returns a rule that keeps live edits on the layer {@code ground} and inside the scene.
     *
     * @return the rule
     */
    @NotNull
    public static GridRule<SceneHead> gridRule() {
        // @start region="gridRule"
        final GridRule<SceneHead> rule = (head, edit) -> {
            if (!edit.layer().equals("ground")) {
                return Optional.of("unknown-layer");
            }
            return edit.within(0, 0, head.width(), head.height()) ? Optional.empty() : Optional.of("out-of-bounds");
        };
        // @end
        return rule;
    }

    /**
     * Returns a rule that keeps the names of markers short.
     *
     * @return the rule
     */
    @NotNull
    public static ObjectRule<SceneHead, Pin> objectRule() {
        // @start region="objectRule"
        final ObjectRule<SceneHead, Pin> rule = (head, edit) ->
                edit.after() == null || edit.after().name().length() <= 40
                        ? Optional.empty() : Optional.of("name-too-long");
        // @end
        return rule;
    }

    /**
     * Declares the scene's parts with rules for its live edits.
     *
     * @return the declaration
     */
    @NotNull
    public static DocumentParts<Scene, SceneHead> withGrid() {
        // @start region="withGrid"
        final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
                .withGrid(SceneParts.TILES, (head, edit) -> edit.within(0, 0, head.width(), head.height())
                        ? Optional.empty() : Optional.of("out-of-bounds"))
                .withObjects(SceneParts.PINS, (head, edit) -> Optional.empty());
        // @end
        return parts;
    }

    /**
     * Declares the scene's parts with the layers its head lists and their kinds, so an agent's generic change never
     * drops one or turns it into another kind.
     *
     * @return the declaration
     */
    @NotNull
    public static DocumentParts<Scene, SceneHead> withLayers() {
        // @start region="withLayers"
        final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
                .withKind(SceneParts.TILES)
                .withKind(SceneParts.PINS)
                .withLayers(head -> Map.of("ground", "tiles", "markers", "pins"));
        // @end
        return parts;
    }

    /**
     * Declares the scene's parts with a rule an agent's generic change of the head has to pass: the scene only grows,
     * since its cells beyond a smaller size would leave the map.
     *
     * @return the declaration
     */
    @NotNull
    public static DocumentParts<Scene, SceneHead> withAgentHeadRule() {
        // @start region="withAgentHeadRule"
        final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
                .withKind(SceneParts.TILES)
                .withAgentHeadRule((before, after) -> after.width() < before.width()
                        || after.height() < before.height()
                        ? Optional.of("The scene only grows; a person shrinks it in the editor.") : Optional.empty());
        // @end
        return parts;
    }

    /**
     * Returns a stamp that names a nameless marker after the scene when it is created live.
     *
     * @return the stamp
     */
    @NotNull
    public static ObjectStamp<SceneHead, Pin> objectStamp() {
        // @start region="objectStamp"
        final ObjectStamp<SceneHead, Pin> stamp = (head, layer, pin) -> new Stamped<>(head,
                pin.name().isEmpty() ? new Pin(head.title() + " marker", pin.x(), pin.y()) : pin);
        // @end
        return stamp;
    }

    /**
     * Declares the scene's parts with a stamp for markers created live.
     *
     * @return the declaration
     */
    @NotNull
    public static DocumentParts<Scene, SceneHead> withObjectsStamped() {
        // @start region="withObjectsStamped"
        final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
                .withObjects(SceneParts.PINS, (head, edit) -> Optional.empty(), (head, layer, pin) ->
                        new Stamped<>(head, pin.name().isEmpty() ? new Pin("Marker", pin.x(), pin.y()) : pin));
        // @end
        return parts;
    }

    /**
     * Declares the scene's parts with markers other documents may point at, which a live delete keeps.
     *
     * @return the declaration
     */
    @NotNull
    public static DocumentParts<Scene, SceneHead> withGuard() {
        // @start region="guardObjects"
        final ReferenceKind pin = ReferenceKind.of(ModuleId.of("acme.scenes"), "pin", LocalizedText.of("Pin"));
        final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
                .withObjects(SceneParts.PINS, (head, edit) -> Optional.empty())
                .withGuard(SceneParts.PINS, pin);
        // @end
        return parts;
    }
}
