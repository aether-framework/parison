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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.tilemap.MapHead;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps what a person's lock protects when an agent changes a map's layers.
 *
 * <p>A layer that is locked, by itself or by a group around it, keeps what a person set: an agent may show or hide
 * it and may lock it, but may not rename, move, unlock, remove or otherwise change it, nor put a layer into a locked
 * group, take one out or change the order inside it. The layer tools and an agent's generic change of a map's head
 * both pass through this one rule, so neither reaches what the other may not.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LayerLocks {

    /**
     * Prevents instantiation; the class only holds the rule.
     */
    private LayerLocks() {
    }

    /**
     * Checks a change of a map's head against the locks of its layers as they were before it.
     *
     * <p>A layer that is not locked before the change may change freely; one that the change locks is protected from
     * the next change on.
     *
     * @param before the head before the change
     * @param after  the head after the change
     * @return the sentence of the refusal for the agent, or empty if the change keeps every lock
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<String> agentChange(@NotNull final MapHead before, @NotNull final MapHead after) {
        final LayerTree was = new LayerTree(before);
        final LayerTree now = new LayerTree(after);
        final Map<String, Layer> changed = after.allLayers().stream()
                .collect(Collectors.toUnmodifiableMap(Layer::id, Function.identity()));
        for (final Layer layer : was.layers()) {
            if (!was.locked(layer.id())) {
                continue;
            }
            final Layer next = changed.get(layer.id());
            if (next == null) {
                return refused(layer, "a person unlocks it in the map before anyone may remove it");
            }
            if (layer.locked() && !next.locked()) {
                return refused(layer, "only a person unlocks it in the map");
            }
            if (!was.group(layer.id()).equals(now.group(layer.id()))) {
                return refused(layer, "a person unlocks it in the map before anyone may move it into or out of a "
                        + "group");
            }
            if (!ids(layer.layers()).equals(ids(next.layers()))) {
                return refused(layer, "a person unlocks it in the map before anyone may add layers to it, take "
                        + "layers out of it or change their order");
            }
            if (!settings(layer, next).equals(settings(next, next))) {
                return refused(layer, "an agent may only show, hide or lock it until a person unlocks it in the map");
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a layer's own settings, with what an agent may change of a locked layer and the layers inside it left
     * out: two layers with equal settings differ at most in that.
     *
     * @param layer the layer
     * @param next  the layer after the change, whose visibility and lock both settings take
     * @return the layer without the layers inside it, shown or hidden and locked as {@code next}
     */
    @NotNull
    private static Layer settings(@NotNull final Layer layer, @NotNull final Layer next) {
        return new Layer(layer.id(), layer.tmxId(), layer.kind(), layer.name(), layer.className(), layer.width(),
                layer.height(), next.visible(), next.locked(), layer.opacity(), layer.tintColor(), layer.offsetX(),
                layer.offsetY(), layer.parallaxX(), layer.parallaxY(), layer.mode(), layer.properties(), layer.data(),
                layer.color(), layer.drawOrder(), layer.image(), layer.repeatX(), layer.repeatY(), List.of(),
                layer.spec(), layer.variant(), layer.form());
    }

    /**
     * Returns the ids of layers in their order.
     *
     * @param layers the layers
     * @return their ids
     */
    @NotNull
    private static List<String> ids(@NotNull final List<Layer> layers) {
        return layers.stream().map(Layer::id).toList();
    }

    /**
     * Words the refusal of a change of a locked layer.
     *
     * @param layer the layer, as it was before the change
     * @param rule  what the lock asks for
     * @return the sentence
     */
    @NotNull
    private static Optional<String> refused(@NotNull final Layer layer, @NotNull final String rule) {
        return Optional.of("The layer " + layer.id() + " (\"" + layer.name() + "\") is locked; " + rule + ". Nothing "
                + "was changed.");
    }
}
