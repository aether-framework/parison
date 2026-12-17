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

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Bake;
import de.splatgames.parison.npc.api.appearance.Baked;
import de.splatgames.parison.npc.api.appearance.Composition;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.RigContent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The composed sprite sheet of an exported character, baked only when a format asks for it.
 *
 * <p>The sheet is never stored: it is made from the character's look, its rig and the rig's part sheets each time an
 * export needs it, by {@link Bake#sheet}. Mapping a character to its export view costs nothing for the sheet; the
 * first {@link #bake()} draws it and later calls return the same result, so several formats of one export share it.
 *
 * <pre>{@code
 * Optional<Baked> sheet = exported.sheet().bake();
 * sheet.ifPresent(baked -> files.add(exported.key() + ".png", baked.png()));
 * }</pre>
 *
 * <p>A character without a look, or whose look's rig is missing, has no sheet: {@link #bake()} is empty. Part sheets
 * that cannot be read are left out of the drawing and listed in {@link Baked#missing()}.
 *
 * <p>Instances are thread-safe. Two sheets are equal only if they are the same object.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportedSheet {

    /**
     * The sheet of a character that has no look.
     */
    @NotNull
    private static final ExportedSheet NONE = new ExportedSheet(null, rig -> Optional.empty(),
            sheet -> Optional.empty());

    /**
     * The look and its variants, or {@code null} for no sheet.
     */
    @Nullable
    private final Appearance appearance;

    /**
     * Finds the content of a rig.
     */
    @NotNull
    private final Function<RigRef, Optional<RigContent>> rigs;

    /**
     * Reads a part sheet image.
     */
    @NotNull
    private final Function<AssetRef, Optional<BufferedImage>> sheets;

    /**
     * The sheets baked so far, by variant id; the base look under the empty string.
     */
    @NotNull
    private final Map<String, Optional<Baked>> baked = new HashMap<>();

    /**
     * Creates a sheet.
     *
     * @param appearance the look and its variants, or {@code null}
     * @param rigs       finds the content of a rig
     * @param sheets     reads a part sheet image
     */
    private ExportedSheet(@Nullable final Appearance appearance,
                          @NotNull final Function<RigRef, Optional<RigContent>> rigs,
                          @NotNull final Function<AssetRef, Optional<BufferedImage>> sheets) {
        this.appearance = appearance;
        this.rigs = rigs;
        this.sheets = sheets;
    }

    /**
     * Returns the sheet of a character that has no look.
     *
     * @return a sheet that never bakes
     */
    @NotNull
    @Contract(pure = true)
    public static ExportedSheet none() {
        return NONE;
    }

    /**
     * Returns the sheet of a look, baked on first use.
     *
     * @param appearance the character's look and its variants
     * @param rigs       finds the content of a rig, or returns empty if the rig is missing
     * @param sheets     reads a part sheet image, or returns empty if it cannot be read
     * @return the sheet
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ExportedSheet of(@NotNull final Appearance appearance,
                                   @NotNull final Function<RigRef, Optional<RigContent>> rigs,
                                   @NotNull final Function<AssetRef, Optional<BufferedImage>> sheets) {
        return new ExportedSheet(Objects.requireNonNull(appearance, "appearance"),
                Objects.requireNonNull(rigs, "rigs"), Objects.requireNonNull(sheets, "sheets"));
    }

    /**
     * Returns whether the character has a look to bake.
     *
     * @return {@code true} if {@link #bake()} may give a sheet
     */
    public boolean present() {
        return this.appearance != null;
    }

    /**
     * Lists the rigs the look and its variants are drawn on, with their frame sizes, without baking anything.
     *
     * <p>The look's rig comes first, then the rig of each variant's look as {@link #bake(String)} draws it, merged
     * into the base look (a locked base keeps its own rig), in the variants' order; a rig drawn on more than once is
     * listed once, and a rig that is missing from the project is left out.
     *
     * @return the rigs; empty if the character has no look
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    public List<ExportedRig> rigs() {
        if (this.appearance == null) {
            return List.of();
        }
        final Set<RigRef> seen = new LinkedHashSet<>();
        final Look base = this.appearance.look();
        seen.add(base.rig());
        for (final Variant variant : this.appearance.variants()) {
            seen.add(Composition.effective(base, variant.look()).rig());
        }
        final List<ExportedRig> rigs = new ArrayList<>();
        for (final RigRef ref : seen) {
            this.rigs.apply(ref).ifPresent(rig -> rigs.add(new ExportedRig(ref, rig.frameWidth(),
                    rig.frameHeight())));
        }
        return List.copyOf(rigs);
    }

    /**
     * Bakes the base look, without any variant, or returns the sheet baked before.
     *
     * @return the baked sheet, or empty if the character has no look or the look's rig is missing
     * @throws IllegalArgumentException if the rig's sheet has more than {@link Bake#MAX_PIXELS} pixels
     */
    @NotNull
    public Optional<Baked> bake() {
        if (this.appearance == null) {
            return Optional.empty();
        }
        return this.bakeOnce("", this.appearance.look());
    }

    /**
     * Bakes the look with one variant merged in, or returns the sheet baked before.
     *
     * @param variant the variant's stable id
     * @return the baked sheet, or empty if the character has no look, no such variant, or the rig is missing
     * @throws NullPointerException     if {@code variant} is {@code null}
     * @throws IllegalArgumentException if the rig's sheet has more than {@link Bake#MAX_PIXELS} pixels
     */
    @NotNull
    public Optional<Baked> bake(@NotNull final String variant) {
        Objects.requireNonNull(variant, "variant");
        if (this.appearance == null) {
            return Optional.empty();
        }
        final Look base = this.appearance.look();
        for (final Variant each : this.appearance.variants()) {
            if (each.id().equals(variant)) {
                return this.bakeOnce("#" + variant, Composition.effective(base, each.look()));
            }
        }
        return Optional.empty();
    }

    /**
     * Bakes a look once per name.
     *
     * @param name the name the result is kept under
     * @param look the look to bake
     * @return the baked sheet, or empty if the rig is missing
     */
    @NotNull
    private synchronized Optional<Baked> bakeOnce(@NotNull final String name, @NotNull final Look look) {
        final Optional<Baked> known = this.baked.get(name);
        if (known != null) {
            return known;
        }
        final Optional<Baked> made = this.rigs.apply(look.rig()).map(rig -> Bake.sheet(rig, look, this.sheets));
        this.baked.put(name, made);
        return made;
    }

    /**
     * Describes the sheet for logs.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return this.appearance == null ? "ExportedSheet[none]" : "ExportedSheet[" + this.appearance.look().rig()
                + "]";
    }
}
