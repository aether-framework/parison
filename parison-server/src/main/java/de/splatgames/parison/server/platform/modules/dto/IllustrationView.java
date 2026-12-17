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

package de.splatgames.parison.server.platform.modules.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One checked illustration of a module, as returned by {@code GET /api/v1/modules/{id}/illustrations/{name}}: the
 * picture as a tree of allowed SVG elements, and the steps of its scene.
 *
 * <p>The browser builds the picture element by element from the tree, never from markup, and colors its layers from
 * the theme. The format is the module's general picture format, the same wherever the picture is shown.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param module  the module id
 * @param name    the name of the illustration
 * @param picture the checked {@code svg} root element
 * @param scene   the scene, or {@code null} for a still picture
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "Illustration", description = "A picture a module ships, checked by the server when it loaded the "
        + "module: a tree of plain SVG shapes in color layers (data-layer ink, accent or wash) without text, links, "
        + "styles or scripts, and optionally the steps of a scene. Build it element by element; never parse it as "
        + "markup. Replace every fill and stroke other than none inside a layer with the layer's theme color.")
public record IllustrationView(
        @Schema(description = "The module id.", example = "acme.tilemap")
        @NotNull String module,
        @Schema(description = "The name of the illustration, unique in the module.", example = "place-objects")
        @NotNull String name,
        @Schema(description = "The svg root element with its viewBox.")
        @NotNull Node picture,
        @Schema(description = "The scene: steps played in order and then from the start again. Absent for a still "
                + "picture.", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Nullable Scene scene) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code module}, {@code name} or {@code picture} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IllustrationView {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(picture, "picture");
    }

    /**
     * One SVG element of a picture.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name       the SVG element name: svg, g, defs, path, rect, circle, ellipse, line, polyline, polygon,
     *                   clipPath or mask
     * @param attributes the attributes by name, sorted
     * @param children   the child elements in document order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "IllustrationNode", description = "One SVG element of an illustration.")
    public record Node(
            @Schema(description = "The SVG element name.", allowableValues = {"svg", "g", "defs", "path", "rect",
                    "circle", "ellipse", "line", "polyline", "polygon", "clipPath", "mask"})
            @NotNull String name,
            @Schema(description = "The attributes by name. data-layer names the color role (ink, accent or wash) of "
                    + "the element and everything in it; data-scene names a layer the scene moves.",
                    example = "{\"data-layer\": \"accent\", \"data-scene\": \"spawn-point\"}")
            @NotNull @Unmodifiable Map<String, String> attributes,
            @ArraySchema(arraySchema = @Schema(description = "The child elements in document order."))
            @NotNull @Unmodifiable List<Node> children) {

        /**
         * Validates the components and copies the attributes and children.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Node {
            Objects.requireNonNull(name, "name");
            attributes = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(attributes,
                    "attributes")));
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }
    }

    /**
     * The scene of an illustration.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param steps         the steps in order
     * @param millis        how long one pass lasts in milliseconds
     * @param stillAfter    how many steps are played before the still frame
     * @param hiddenAtStart the layers hidden when the scene starts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "IllustrationScene", description = "The steps of a scene, from the fixed presets of the shell.")
    public record Scene(
            @ArraySchema(arraySchema = @Schema(description = "The steps in the order they play."))
            @NotNull @Unmodifiable List<Step> steps,
            @Schema(description = "How long one pass lasts, in milliseconds; at most 12000.", example = "2800")
            int millis,
            @Schema(description = "How many steps play before the still frame: the frame shown before the scene "
                    + "plays, while it is paused, and instead of it under reduced motion.", example = "3")
            int stillAfter,
            @ArraySchema(arraySchema = @Schema(description = "The layers hidden when the scene starts, because a "
                    + "step first lets them appear."))
            @NotNull @Unmodifiable List<String> hiddenAtStart) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Scene {
            steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
            hiddenAtStart = List.copyOf(Objects.requireNonNull(hiddenAtStart, "hiddenAtStart"));
        }
    }

    /**
     * One step of a scene.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param kind   what happens: pointTo, click, layerIn, layerOut, swap, hold or still
     * @param layer  the layer it happens to, or {@code null} for click, hold and still
     * @param to     the layer that appears in a swap, or {@code null}
     * @param millis how long the step lasts in milliseconds
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "IllustrationStep", description = "One step of a scene.")
    public record Step(
            @Schema(description = "What happens: pointTo moves the pointer to the middle of a layer (600 ms), "
                    + "click presses it (300 ms), layerIn and layerOut let a layer appear or disappear (400 ms), "
                    + "swap replaces layer by to (500 ms), hold keeps the picture (100 to 4000 ms), still marks the "
                    + "still frame (0 ms).", allowableValues = {"pointTo", "click", "layerIn", "layerOut", "swap",
                    "hold", "still"})
            @NotNull String kind,
            @Schema(description = "The layer the step happens to; absent for click, hold and still.",
                    example = "spawn-point", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String layer,
            @Schema(description = "The layer that appears in a swap; absent otherwise.", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Nullable String to,
            @Schema(description = "How long the step lasts, in milliseconds.", example = "400")
            int millis) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Step {
            Objects.requireNonNull(kind, "kind");
        }
    }
}
