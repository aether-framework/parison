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

package de.splatgames.parison.map.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The inputs and outputs of the Map module's object tools: {@link MapAgent#OBJECTS_ADD},
 * {@link MapAgent#OBJECTS_CHANGE} and {@link MapAgent#OBJECTS_REMOVE}.
 *
 * <p>A change or removal names the fingerprint {@code seen} that {@link MapAgent#OBJECTS_READ} returned for the
 * object. When the object changed since, the whole call changes nothing and says which objects to read again, so an
 * agent never overwrites what a person did after it looked. Each object changed travels as one live operation, which
 * checks once more that nobody changed the same fields in the meantime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ObjectWriting {

    /**
     * The most objects one call adds, changes or removes.
     */
    public static final int MAX_OBJECTS = 50;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private ObjectWriting() {
    }

    /**
     * The input of {@link MapAgent#OBJECTS_ADD}.
     *
     * @param map     the map's id
     * @param layer   the object layer's id
     * @param objects the objects to add, drawn after the layer's other objects in this order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record AddObjects(@ToolField("Id of the map") String map,
                             @ToolField("Id of an object layer, as map_read returned it") String layer,
                             @ToolField(value = "The objects to add, at most 50", maxItems = MAX_OBJECTS)
                             List<NewObject> objects) {
    }

    /**
     * One object to add.
     *
     * @param name       the name; empty for none
     * @param type       the class; empty for none
     * @param shape      the shape
     * @param x          the horizontal position in pixels
     * @param y          the vertical position in pixels
     * @param width      the width in pixels; 0 when absent
     * @param height     the height in pixels; 0 when absent
     * @param rotation   the rotation in degrees, clockwise; 0 when absent
     * @param gid        the tile a tile object shows; absent for an object that is no tile
     * @param properties the custom properties
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NewObject(@ToolField(value = "Name; empty for none", maxLength = 200, example = "Well")
                            String name,
                            @ToolField(value = "Class; absent for none", maxLength = 200, example = "landmark")
                            Optional<String> type,
                            @ToolField("Shape; a tile object is a RECTANGLE with a gid") NewShape shape,
                            @ToolField("Horizontal position in pixels") double x,
                            @ToolField("Vertical position in pixels") double y,
                            @ToolField("Width in pixels") Optional<Double> width,
                            @ToolField("Height in pixels") Optional<Double> height,
                            @ToolField("Rotation in degrees, clockwise") Optional<Double> rotation,
                            @ToolField(value = "Tile the object shows, a gid with its flip bits; absent for none",
                                    min = 1, max = CellWriting.MAX_VALUE) Optional<Long> gid,
                            @ToolField(value = "Custom properties, at most 50", maxItems = 50)
                            List<PropertyValue> properties) {
    }

    /**
     * The shapes an agent adds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum NewShape {

        /**
         * A rectangle, or a tile when the object has a gid.
         */
        RECTANGLE,

        /**
         * An ellipse inside its width and height.
         */
        ELLIPSE,

        /**
         * A point, without size.
         */
        POINT
    }

    /**
     * A custom property's value.
     *
     * @param name  the property's name
     * @param type  its type for a new property: {@code string}, {@code int}, {@code float}, {@code bool} or
     *              {@code color}; an existing property keeps its own
     * @param value the value as text, such as {@code 12}, {@code true} or {@code #ff8800}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PropertyValue(@ToolField(value = "Name of the property", maxLength = 200) String name,
                                @ToolField(value = "Type of a new property: string, int, float, bool or color; "
                                        + "absent for string. An existing property keeps its type",
                                        maxLength = 16) Optional<String> type,
                                @ToolField(value = "Value as text", maxLength = 2000) String value) {
    }

    /**
     * The output of {@link MapAgent#OBJECTS_ADD}.
     *
     * @param added the objects added, in the order asked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ObjectsAdded(@ToolField("The objects added, in the order asked") List<Added> added) {

        /**
         * One object added.
         *
         * @param id   the object's stable id
         * @param name the object's name
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Added(@ToolField("Stable id of the new object") String id,
                            @ToolField("Name of the new object") String name) {
        }
    }

    /**
     * The input of {@link MapAgent#OBJECTS_CHANGE}.
     *
     * @param map     the map's id
     * @param changes the objects to change, each once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ChangeObjects(@ToolField("Id of the map") String map,
                                @ToolField(value = "The objects to change, each at most once, at most 50",
                                        maxItems = MAX_OBJECTS) List<Change> changes) {

        /**
         * One object to change: only the values given change.
         *
         * @param layer      the object layer's id
         * @param id         the object's stable id
         * @param seen       the fingerprint objects_read returned for the object
         * @param name       the new name
         * @param type       the new class
         * @param x          the new horizontal position in pixels
         * @param y          the new vertical position in pixels
         * @param width      the new width in pixels
         * @param height     the new height in pixels
         * @param rotation   the new rotation in degrees
         * @param visible    whether the object is shown
         * @param properties custom properties to set; one the object has keeps its type, a new one is added
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Change(@ToolField("Id of the object layer") String layer,
                             @ToolField("Stable id of the object") String id,
                             @ToolField("The fingerprint objects_read returned for the object") String seen,
                             @ToolField(value = "New name", maxLength = 200) Optional<String> name,
                             @ToolField(value = "New class", maxLength = 200) Optional<String> type,
                             @ToolField("New horizontal position in pixels") Optional<Double> x,
                             @ToolField("New vertical position in pixels") Optional<Double> y,
                             @ToolField("New width in pixels") Optional<Double> width,
                             @ToolField("New height in pixels") Optional<Double> height,
                             @ToolField("New rotation in degrees, clockwise") Optional<Double> rotation,
                             @ToolField("Whether the object is shown") Optional<Boolean> visible,
                             @ToolField(value = "Custom properties to set, at most 50", maxItems = 50)
                             List<PropertyValue> properties) {
        }
    }

    /**
     * The output of {@link MapAgent#OBJECTS_CHANGE}.
     *
     * @param changed   how many objects the call changes
     * @param unchanged how many objects already held every value asked for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ObjectsChanged(@ToolField("How many objects the call changes") int changed,
                                 @ToolField("How many objects already held every value asked for") int unchanged) {
    }

    /**
     * The input of {@link MapAgent#OBJECTS_REMOVE}.
     *
     * @param map     the map's id
     * @param objects the objects to remove, each once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record RemoveObjects(@ToolField("Id of the map") String map,
                                @ToolField(value = "The objects to remove, each at most once, at most 50",
                                        maxItems = MAX_OBJECTS) List<Removal> objects) {

        /**
         * One object to remove.
         *
         * @param layer the object layer's id
         * @param id    the object's stable id
         * @param seen  the fingerprint objects_read returned for the object
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public record Removal(@ToolField("Id of the object layer") String layer,
                              @ToolField("Stable id of the object") String id,
                              @ToolField("The fingerprint objects_read returned for the object") String seen) {
        }
    }

    /**
     * The output of {@link MapAgent#OBJECTS_REMOVE}.
     *
     * @param removed how many objects the call removes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ObjectsRemoved(@ToolField("How many objects the call removes") int removed) {
    }
}
