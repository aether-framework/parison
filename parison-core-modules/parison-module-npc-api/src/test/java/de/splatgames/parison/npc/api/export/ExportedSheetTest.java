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

package de.splatgames.parison.npc.api.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.Direction;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that an exported sheet names the rigs its look and variants are drawn on, with their frame sizes, without
 * baking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportedSheetTest {

    /**
     * A sheet image.
     */
    @NotNull
    private static final AssetRef SHEET = AssetRef.of(new UUID(0, 7));

    @Test
    @DisplayName("the rigs of the look and of every variant, each once, in order, with their frame sizes")
    void rigs() {
        final Map<String, RigContent> rigs = Map.of("body", rig(48, 48), "small", rig(16, 24));
        final AtomicInteger images = new AtomicInteger();
        final Appearance appearance = new Appearance(look("body"), List.of(variant("a", "small"),
                variant("b", "body"), variant("c", "small"), variant("d", "gone")));
        final ExportedSheet sheet = ExportedSheet.of(appearance,
                ref -> Optional.ofNullable(rigs.get(ref.rig().id())), image -> {
                    images.incrementAndGet();
                    return Optional.empty();
                });

        assertThat(sheet.rigs()).containsExactly(
                new ExportedRig(new RigRef(DocumentRef.of("body")), 48, 48),
                new ExportedRig(new RigRef(DocumentRef.of("small")), 16, 24));
        assertThat(images).as("naming the rigs bakes nothing").hasValue(0);
    }

    @Test
    @DisplayName("a sheet without a look, or whose rigs are all missing, names no rig")
    void noRigs() {
        assertThat(ExportedSheet.none().rigs()).isEmpty();
        assertThat(ExportedSheet.of(new Appearance(look("gone"), List.of()), ref -> Optional.empty(),
                image -> Optional.empty()).rigs()).isEmpty();
    }

    @Test
    @DisplayName("a locked look keeps its rig, so a variant on another rig adds none")
    void lockedLook() {
        final Map<String, RigContent> rigs = Map.of("body", rig(48, 48), "small", rig(16, 24));
        final Look locked = new Look.Layered(new RigRef(DocumentRef.of("body")), "body", Map.of(), true);
        final ExportedSheet sheet = ExportedSheet.of(new Appearance(locked, List.of(variant("a", "small"))),
                ref -> Optional.ofNullable(rigs.get(ref.rig().id())), image -> Optional.empty());

        assertThat(sheet.rigs()).containsExactly(new ExportedRig(new RigRef(DocumentRef.of("body")), 48, 48));
    }

    @Test
    @DisplayName("a rig's frame size is positive")
    void positiveSize() {
        final RigRef rig = new RigRef(DocumentRef.of("body"));

        assertThatThrownBy(() -> new ExportedRig(rig, 0, 48)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExportedRig(rig, 48, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExportedRig(null, 48, 48)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Makes a look drawn from one sheet on a rig.
     *
     * @param rig the rig's document id
     * @return the look
     */
    @NotNull
    private static Look look(@NotNull final String rig) {
        return new Look.Sheet(new RigRef(DocumentRef.of(rig)), SHEET);
    }

    /**
     * Makes a variant drawn on a rig.
     *
     * @param id  the last character of its id
     * @param rig the rig's document id
     * @return the variant
     */
    @NotNull
    private static Variant variant(@NotNull final String id, @NotNull final String rig) {
        return new Variant("0190f1a2-0000-7000-8000-00000000a1b" + id, "Variant " + id, Condition.ALWAYS, 0, 1,
                look(rig));
    }

    /**
     * Makes a rig with one direction and one animation.
     *
     * @param width  the frame width
     * @param height the frame height
     * @return the rig
     */
    @NotNull
    private static RigContent rig(final int width, final int height) {
        return new RigContent(width, height, 2, new Foot(width / 2, height - 2, 10, 4),
                List.of(new Direction("down", "Down")),
                List.of(new Animation("idle", "Idle", 0, 2, List.of(100, 100), List.of("down"), true)),
                List.of(), List.of(), List.of(), List.of(), List.of());
    }
}
