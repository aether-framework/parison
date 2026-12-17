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

package de.splatgames.parison.map.api.layer;

import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.VariantBinding;
import de.splatgames.parison.map.api.tileset.Image;
import de.splatgames.parison.module.api.parts.grid.Grid;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One layer of a map's layer tree: tiles, objects, an image, a group of layers, or data.
 *
 * <p>A layer has two ids. {@link #id()} is Parison's stable id, which never changes and names the layer's cells or
 * objects in the map's parts; {@link #tmxId()} is the integer id Tiled gives it, kept from the file and written back.
 * The components that belong to one kind are empty or neutral for the others: only a tile layer has
 * {@link #data()}, only an object layer a {@link #color()} and {@link #drawOrder()}, only an image layer an
 * {@link #image()}, only a group {@link #layers()}, only a data layer a {@link #spec()}.
 *
 * <h2>Defaults</h2>
 * Tiled leaves out a visible layer's visibility, an unlocked layer's lock, an opacity of 1, offsets of 0, parallax
 * factors of 1, the blend mode {@code normal} and the draw order {@code topdown}; a writer does the same unless the
 * layer's form says the file wrote them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id         the stable id: 1 to 64 letters, digits, dots, underscores, colons and hyphens
 * @param tmxId      the id Tiled gives the layer, unique in its map; 0 for a layer Tiled has not numbered
 * @param kind       the kind
 * @param name       the name
 * @param className  the class; empty for none
 * @param width      the columns of a tile layer, or 0
 * @param height     the rows of a tile layer, or 0
 * @param visible    whether the layer is shown
 * @param locked     whether the layer is locked against edits
 * @param opacity    the opacity from 0 to 1
 * @param tintColor  the color multiplied into what the layer draws, as Tiled writes it, if one is set
 * @param offsetX    the horizontal offset in pixels
 * @param offsetY    the vertical offset in pixels
 * @param parallaxX  the horizontal parallax factor
 * @param parallaxY  the vertical parallax factor
 * @param mode       the blend mode, such as {@code multiply}, if one other than {@code normal} is set
 * @param properties the custom properties, in order
 * @param data       how a tile layer writes its cells
 * @param color      the color of an object layer's objects, if one is set
 * @param drawOrder  an object layer's draw order, {@code topdown} or {@code index}, if written
 * @param image      an image layer's image
 * @param repeatX    whether an image layer repeats horizontally
 * @param repeatY    whether an image layer repeats vertically
 * @param layers     a group's layers, in drawing order
 * @param spec       what a data layer's cells mean
 * @param variant    the variant value the layer shows under, if it is bound to one
 * @param form       how the file wrote the layer, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LayerKind
 */
public record Layer(@NotNull String id,
                    int tmxId,
                    @NotNull LayerKind kind,
                    @NotNull String name,
                    @NotNull String className,
                    int width,
                    int height,
                    boolean visible,
                    boolean locked,
                    double opacity,
                    @NotNull Optional<String> tintColor,
                    double offsetX,
                    double offsetY,
                    double parallaxX,
                    double parallaxY,
                    @NotNull Optional<String> mode,
                    @NotNull @Unmodifiable List<Property> properties,
                    @NotNull Optional<TileData> data,
                    @NotNull Optional<String> color,
                    @NotNull Optional<String> drawOrder,
                    @NotNull Optional<Image> image,
                    boolean repeatX,
                    boolean repeatY,
                    @NotNull @Unmodifiable List<Layer> layers,
                    @NotNull Optional<DataLayerSpec> spec,
                    @NotNull Optional<VariantBinding> variant,
                    @NotNull Optional<SourceForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the id is not a layer id, the Tiled id or a size is negative, a number is
     *                                  not finite, the opacity lies outside 0 to 1, or a group's layers are given for
     *                                  another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Layer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(tintColor, "tintColor");
        Objects.requireNonNull(mode, "mode");
        properties = List.copyOf(properties);
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(color, "color");
        Objects.requireNonNull(drawOrder, "drawOrder");
        Objects.requireNonNull(image, "image");
        layers = List.copyOf(layers);
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(variant, "variant");
        Objects.requireNonNull(form, "form");
        if (!Grid.isLayerId(id)) {
            throw new IllegalArgumentException("\"" + id + "\" is no layer id; use 1 to 64 letters, digits, dots, "
                    + "underscores, colons and hyphens");
        }
        if (tmxId < 0 || width < 0 || height < 0) {
            throw new IllegalArgumentException("A layer's Tiled id and size are at least 0");
        }
        if (!Double.isFinite(offsetX) || !Double.isFinite(offsetY) || !Double.isFinite(parallaxX)
                || !Double.isFinite(parallaxY)) {
            throw new IllegalArgumentException("A layer's offsets and parallax factors are finite");
        }
        if (!(opacity >= 0.0 && opacity <= 1.0)) {
            throw new IllegalArgumentException("A layer's opacity lies from 0 to 1, not " + opacity);
        }
        if (!layers.isEmpty() && kind != LayerKind.GROUP) {
            throw new IllegalArgumentException("Only a group has layers");
        }
    }

    /**
     * Returns a visible, unlocked layer of a kind with Tiled's defaults and nothing else.
     *
     * @param id    the stable id
     * @param tmxId the Tiled id
     * @param kind  the kind
     * @param name  the name
     * @return the layer; a tile layer has CSV data and a size of 0 by 0
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the id is not a layer id or the Tiled id is negative
     */
    @NotNull
    public static Layer of(@NotNull final String id,
                           final int tmxId,
                           @NotNull final LayerKind kind,
                           @NotNull final String name) {
        return new Layer(id, tmxId, kind, name, "", 0, 0, true, false, 1.0, Optional.empty(), 0.0, 0.0, 1.0, 1.0,
                Optional.empty(), List.of(), kind == LayerKind.TILES ? Optional.of(TileData.csv()) : Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, false, List.of(), Optional.empty(),
                Optional.empty(), Optional.empty());
    }
}
