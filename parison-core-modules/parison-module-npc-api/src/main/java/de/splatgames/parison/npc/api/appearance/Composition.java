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


package de.splatgames.parison.npc.api.appearance;

import de.splatgames.parison.npc.api.rig.Color;
import de.splatgames.parison.npc.api.rig.Palette;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.Ramp;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Rule;
import de.splatgames.parison.npc.api.rig.Slot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Turns a look into what is drawn: merges a variant into a look, and lists the layers of a look in drawing order.
 *
 * <p>The browser's preview follows the same rules, and both run the same cases, so a character looks the same in
 * the editor and in an export. Drawing never fails on a look that names what its rig does not have: such parts,
 * slots, bodies, palettes and ramps are passed over, and the document's checks report them.
 *
 * {@snippet lang=java :
 * Look today = Composition.effective(appearance.look(),
 *         VariantChoice.pick(appearance.variants(), holds, characterId, day).map(Variant::look));
 * for (Layer layer : Composition.layers(rig, today)) {
 *     draw(layer.sheet(), layer.recolor());
 * }
 * }
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Composition {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Composition() {
    }

    /**
     * Returns the look a character wears while a variant applies, or its base look when none does.
     *
     * @param base    the base look
     * @param variant the look of the variant that applies, or empty
     * @return the look worn
     * @throws NullPointerException if an argument is {@code null}
     * @see #effective(Look, Look)
     */
    @NotNull
    @Contract(pure = true)
    public static Look effective(@NotNull final Look base, @NotNull final Optional<Look> variant) {
        Objects.requireNonNull(base, "base");
        return Objects.requireNonNull(variant, "variant").map(over -> effective(base, over)).orElse(base);
    }

    /**
     * Merges a variant's look into a base look.
     *
     * <p>When both are dressed from the same rig the variant changes the base slot by slot: its body when it names
     * one, its parts and its recolors win, and the body, slots and palettes it leaves out keep the base's. A
     * {@linkplain Look.Layered#locked() locked} base keeps its own body, parts and recolors and takes from the variant
     * only what it leaves open. In every other case - a hand-drawn sheet on either side, or another rig - the
     * variant's look replaces an open base and leaves a locked one as it is. The merge keeps the base's order and
     * appends what the variant adds.
     *
     * @param base the base look
     * @param over the variant's look
     * @return the merged look
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Look effective(@NotNull final Look base, @NotNull final Look over) {
        Objects.requireNonNull(over, "over");
        final boolean locked = Objects.requireNonNull(base, "base") instanceof Look.Layered layered
                && layered.locked();
        if (!(base instanceof final Look.Layered below) || !(over instanceof final Look.Layered above)
                || !below.rig().equals(above.rig())) {
            return locked ? base : over;
        }
        return new Look.Layered(below.rig(), locked ? below.bodyType() : above.body().orElse(below.bodyType()),
                merge(below.parts(), above.parts(), locked), below.locked(),
                merge(below.recolors(), above.recolors(), locked));
    }

    /**
     * Lists the layers of a look in drawing order, bottom first.
     *
     * <p>A hand-drawn sheet is one layer with the recolors of every palette the look recolors. A layered look draws
     * its body's slots in the body's {@linkplain RigContent#drawOrder(String) draw order}: each slot holds the
     * chosen part, provided the part belongs to the look's rig, goes into that slot and fits the body. Every
     * {@link Rule} whose slot holds one of its parts hides its slots and swaps its parts (the first rule naming a part
     * decides its swap; a swap to a part the body does not fit is passed over). A layer recolors the palettes its
     * part is drawn in. A look that names no body draws the slots in the rig's order and only parts made for every
     * body.
     *
     * @param rig  the content of the look's rig
     * @param look the look
     * @return the layers, bottom first
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static List<Layer> layers(@NotNull final RigContent rig, @NotNull final Look look) {
        Objects.requireNonNull(rig, "rig");
        return switch (Objects.requireNonNull(look, "look")) {
            case Look.Sheet sheet -> List.of(new Layer(Optional.empty(), Optional.empty(), sheet.sheet(),
                    recolor(rig, sheet.recolors(), List.copyOf(sheet.recolors().keySet()))));
            case Look.Layered layered -> layers(rig, layered);
        };
    }

    /**
     * Lists the layers of a dressed look.
     *
     * @param rig  the content of the look's rig
     * @param look the look
     * @return the layers, bottom first
     */
    @NotNull
    @Unmodifiable
    private static List<Layer> layers(@NotNull final RigContent rig, @NotNull final Look.Layered look) {
        final Map<String, Part> chosen = new LinkedHashMap<>();
        look.parts().forEach((slot, choice) -> {
            if (choice.part().rig().equals(look.rig().rig())) {
                rig.part(choice.part().part())
                        .filter(part -> part.slot().equals(slot) && look.fits(part))
                        .ifPresent(part -> chosen.put(slot, part));
            }
        });
        final Set<String> hidden = new HashSet<>();
        final Map<String, String> swaps = new LinkedHashMap<>();
        for (final Rule rule : rig.rules()) {
            final Part trigger = chosen.get(rule.slot());
            if (trigger != null && rule.firedBy(trigger.id())) {
                hidden.addAll(rule.hides());
                rule.swaps().forEach(swaps::putIfAbsent);
            }
        }
        final List<Layer> layers = new ArrayList<>();
        final List<String> order = look.body().map(rig::drawOrder)
                .orElseGet(() -> rig.slots().stream().map(Slot::key).toList());
        for (final String slot : order) {
            final Part part = chosen.get(slot);
            if (part == null || hidden.contains(slot)) {
                continue;
            }
            final Part drawn = Optional.ofNullable(swaps.get(part.id())).flatMap(rig::part)
                    .filter(look::fits).orElse(part);
            layers.add(new Layer(Optional.of(slot), Optional.of(drawn.id()), drawn.sheet(),
                    recolor(rig, look.recolors(), drawn.palettes())));
        }
        return List.copyOf(layers);
    }

    /**
     * Collects the color replacements of some palettes; for a source color two palettes share, the first palette
     * decides.
     *
     * @param rig      the rig
     * @param recolors the look's ramp per palette key
     * @param palettes the keys of the palettes to recolor, in order
     * @return source color to new color
     */
    @NotNull
    private static Map<Color, Color> recolor(@NotNull final RigContent rig,
                                             @NotNull final Map<String, String> recolors,
                                             @NotNull final List<String> palettes) {
        final Map<Color, Color> result = new LinkedHashMap<>();
        for (final String key : palettes) {
            final String rampKey = recolors.get(key);
            final Optional<Palette> palette = rig.palette(key);
            if (rampKey == null || palette.isEmpty()) {
                continue;
            }
            final Optional<Ramp> ramp = palette.get().ramps().stream()
                    .filter(candidate -> candidate.key().equals(rampKey)).findFirst();
            if (ramp.isEmpty()) {
                continue;
            }
            final List<Color> source = palette.get().source();
            for (int index = 0; index < source.size(); index++) {
                result.putIfAbsent(source.get(index), ramp.get().colors().get(index));
            }
        }
        return result;
    }

    /**
     * Merges two maps: the base's keys in order, then the variant's new keys; on a shared key the variant wins unless
     * the base is locked.
     *
     * @param base   the base's map
     * @param over   the variant's map
     * @param locked whether the base wins on shared keys
     * @param <V>    the value type
     * @return the merged map
     */
    @NotNull
    private static <V> Map<String, V> merge(@NotNull final Map<String, V> base, @NotNull final Map<String, V> over,
                                            final boolean locked) {
        final Map<String, V> merged = new LinkedHashMap<>(base);
        over.forEach((key, value) -> {
            if (!locked || !merged.containsKey(key)) {
                merged.put(key, value);
            }
        });
        return merged;
    }
}
