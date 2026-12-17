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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.VariantBinding;
import de.splatgames.parison.map.api.tilemap.VariantDimension;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The chosen value of some of a map's variant dimensions, such as {@code season = winter}: the state of the world a
 * question about walkability or routes is asked in, so a frozen lake can be crossed in winter.
 *
 * <p>A dimension that is not named stands at its {@linkplain VariantDimension#base() base}. A value names a dimension
 * by its {@linkplain VariantDimension#id() id}; a dimension or value a map does not have is not an error here, the
 * map answers as if it were not named.
 *
 * <p>A layer bound to a variant ({@link Layer#variant()}) is part of the map under these values when the value chosen
 * for its dimension is the one it is bound to; a layer inside a group follows the innermost binding on its way up, its
 * own first. A layer bound to a dimension the map does not declare is left out, as the map view leaves it out.
 * {@link #layersLeftOut(MapHead)} answers which layers that leaves out, such as the summer layers of
 * {@code BASE.with("season", "winter")}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param values the chosen value by dimension id, in the order of insertion; neither ids nor values are empty
 * @author Erik Pförtner
 * @since 0.1.0
 * @see VariantDimension
 */
public record VariantValues(@NotNull @Unmodifiable Map<String, String> values) {

    /**
     * No dimension named: every dimension stands at its base.
     */
    @NotNull
    public static final VariantValues BASE = new VariantValues(Map.of());

    /**
     * Validates and copies the values, keeping their order.
     *
     * @throws NullPointerException     if {@code values} or a key or value of it is {@code null}
     * @throws IllegalArgumentException if a dimension id or a value is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VariantValues {
        Objects.requireNonNull(values, "values");
        final Map<String, String> copy = new LinkedHashMap<>();
        values.forEach((dimension, value) -> {
            Objects.requireNonNull(dimension, "dimension");
            Objects.requireNonNull(value, "value");
            if (dimension.isEmpty() || value.isEmpty()) {
                throw new IllegalArgumentException("A variant value names a dimension and a value, unlike \""
                        + dimension + "\" = \"" + value + "\"");
            }
            copy.put(dimension, value);
        });
        values = Collections.unmodifiableMap(copy);
    }

    /**
     * Returns the values of the given map.
     *
     * @param values the chosen value by dimension id
     * @return the values
     * @throws NullPointerException     if {@code values} or a key or value of it is {@code null}
     * @throws IllegalArgumentException if a dimension id or a value is empty
     */
    @NotNull
    @Contract("_ -> new")
    public static VariantValues of(@NotNull final Map<String, String> values) {
        return new VariantValues(values);
    }

    /**
     * Returns the value chosen for a dimension.
     *
     * @param dimension the dimension's id
     * @return the value, or empty if the dimension stands at its base
     * @throws NullPointerException if {@code dimension} is {@code null}
     */
    @NotNull
    public Optional<String> value(@NotNull final String dimension) {
        return Optional.ofNullable(this.values.get(Objects.requireNonNull(dimension, "dimension")));
    }

    /**
     * Returns these values with one dimension set, replacing its earlier value.
     *
     * @param dimension the dimension's id
     * @param value     the value
     * @return the new values
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if an argument is empty
     */
    @NotNull
    @Contract("_, _ -> new")
    public VariantValues with(@NotNull final String dimension, @NotNull final String value) {
        final Map<String, String> copy = new LinkedHashMap<>(this.values);
        copy.put(Objects.requireNonNull(dimension, "dimension"), Objects.requireNonNull(value, "value"));
        return new VariantValues(copy);
    }
    /**
     * Returns the value chosen for a dimension of a map: the named value when the dimension has it, its base
     * otherwise.
     *
     * @param dimension the map's dimension
     * @return the value the dimension stands at under these values
     * @throws NullPointerException if {@code dimension} is {@code null}
     */
    @NotNull
    public String chosen(@NotNull final VariantDimension dimension) {
        Objects.requireNonNull(dimension, "dimension");
        final String named = this.values.get(dimension.id());
        return named != null && dimension.values().contains(named) ? named : dimension.base();
    }

    /**
     * Returns the layers of a map that these values leave out: every layer, groups included, whose innermost binding
     * names a dimension the map does not declare or another value than the one {@linkplain #chosen chosen} for it.
     *
     * @param head the map's head
     * @return the stable ids of the layers left out; empty when no layer is bound to a variant
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<String> layersLeftOut(@NotNull final MapHead head) {
        Objects.requireNonNull(head, "head");
        final Map<String, String> chosen = new HashMap<>();
        for (final VariantDimension dimension : head.variants()) {
            chosen.putIfAbsent(dimension.id(), this.chosen(dimension));
        }
        final Set<String> leftOut = new HashSet<>();
        leaveOut(head.layers(), null, chosen, leftOut);
        return Set.copyOf(leftOut);
    }

    /**
     * Collects the layers of a level of the tree that are left out.
     *
     * @param layers  the layers of the level
     * @param binding the innermost binding of the groups above, or {@code null}
     * @param chosen  the chosen value by dimension id
     * @param leftOut the layers left out so far, added to
     */
    private static void leaveOut(@NotNull final List<Layer> layers,
                                 @Nullable final VariantBinding binding,
                                 @NotNull final Map<String, String> chosen,
                                 @NotNull final Set<String> leftOut) {
        for (final Layer layer : layers) {
            final VariantBinding effective = layer.variant().orElse(binding);
            if (effective != null && !effective.value().equals(chosen.get(effective.dimension()))) {
                leftOut.add(layer.id());
            }
            if (layer.kind() == LayerKind.GROUP) {
                leaveOut(layer.layers(), effective, chosen, leftOut);
            }
        }
    }
}
