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


package de.splatgames.parison.npc.api.rig;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.npc.api.internal.Checks;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A rig, the content of a {@code core.npc:rig} document: the frame layout every sheet of the rig follows, the bodies,
 * the slots and the parts that characters are dressed from, the rules that decide what is drawn and the palettes
 * looks recolor.
 *
 * <p>Every sheet of a rig, a part's or a hand-drawn character's, is laid out the same way: frames of
 * {@code frameWidth} by {@code frameHeight} pixels, {@code columns} to a row, numbered from the top left; an
 * {@link Animation} names which frames it shows for each direction. {@link #frame(String, String, int)} finds one.
 *
 * <p>The constructor checks only what one element decides alone and that keys are distinct, so that two people
 * changing a rig at the same time can always store the combination; whether animations, bodies, parts, rules and
 * looks name what the rig has is reported as a problem of the document instead, and drawing passes over what it
 * does not find.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param frameWidth  the width of one frame in pixels, in {@code 1..}{@value #MAX_FRAME_SIZE}
 * @param frameHeight the height of one frame in pixels, in {@code 1..}{@value #MAX_FRAME_SIZE}
 * @param columns     the number of frames in one row of a sheet, in {@code 1..}{@value #MAX_COLUMNS}
 * @param foot        where a character stands in its frame
 * @param directions  the directions animations face, in sheet order; distinct keys
 * @param animations  the animations; distinct keys
 * @param bodyTypes   the bodies, in the order they are shown; distinct keys
 * @param slots       the slots, in the order they are drawn, bottom first; distinct keys
 * @param parts       the parts; distinct ids, each in one of the slots
 * @param rules       the drawing rules; distinct ids
 * @param palettes    the palettes; distinct keys
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RigContent(int frameWidth,
                         int frameHeight,
                         int columns,
                         @NotNull Foot foot,
                         @NotNull @Unmodifiable List<Direction> directions,
                         @NotNull @Unmodifiable List<Animation> animations,
                         @NotNull @Unmodifiable List<BodyType> bodyTypes,
                         @NotNull @Unmodifiable List<Slot> slots,
                         @NotNull @Unmodifiable List<Part> parts,
                         @NotNull @Unmodifiable List<Rule> rules,
                         @NotNull @Unmodifiable List<Palette> palettes) {

    /**
     * The largest width or height of a frame, in pixels.
     */
    public static final int MAX_FRAME_SIZE = 4096;

    /**
     * The most frames in one row of a sheet.
     */
    public static final int MAX_COLUMNS = 256;

    /**
     * The stored form: the record form of every component; a missing list reads as empty.
     */
    @NotNull
    public static final Codec<RigContent> CODEC = RecordCodecs.derive(RigContent.class);

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a frame size or the columns are out of range, two elements share a key or
     *                                  id, or a part names a slot the rig does not have
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RigContent {
        if (frameWidth < 1 || frameHeight < 1 || frameWidth > MAX_FRAME_SIZE || frameHeight > MAX_FRAME_SIZE) {
            throw new IllegalArgumentException("A rig's frame is 1 to " + MAX_FRAME_SIZE + " pixels each way, not "
                    + frameWidth + " by " + frameHeight);
        }
        if (columns < 1 || columns > MAX_COLUMNS) {
            throw new IllegalArgumentException("A rig's sheet has 1 to " + MAX_COLUMNS + " columns, not " + columns);
        }
        Objects.requireNonNull(foot, "foot");
        directions = List.copyOf(directions);
        animations = List.copyOf(animations);
        bodyTypes = List.copyOf(bodyTypes);
        slots = List.copyOf(slots);
        parts = List.copyOf(parts);
        rules = List.copyOf(rules);
        palettes = List.copyOf(palettes);
        Checks.distinct(directions, Direction::key, "directions");
        Checks.distinct(animations, Animation::key, "animations");
        Checks.distinct(bodyTypes, BodyType::key, "body types");
        Checks.distinct(slots, Slot::key, "slots");
        Checks.distinct(parts, Part::id, "parts");
        Checks.distinct(rules, Rule::id, "rules");
        Checks.distinct(palettes, Palette::key, "palettes");
        final Set<String> slotKeys = slots.stream().map(Slot::key).collect(Collectors.toUnmodifiableSet());
        for (final Part part : parts) {
            if (!slotKeys.contains(part.slot())) {
                throw new IllegalArgumentException("The part " + part.name() + " goes into the slot " + part.slot()
                        + ", which the rig does not have");
            }
        }
    }

    /**
     * Makes a rig of one frame per row, standing at the bottom center of its frame, without directions, animations,
     * rules or palettes.
     *
     * @param frameWidth  the width of one frame in pixels
     * @param frameHeight the height of one frame in pixels
     * @param bodyTypes   the bodies
     * @param slots       the slots, bottom first
     * @param parts       the parts
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a frame size is out of range, two elements share a key or id, or a part
     *                                  names a slot the rig does not have
     */
    public RigContent(final int frameWidth, final int frameHeight, @NotNull final List<BodyType> bodyTypes,
                      @NotNull final List<Slot> slots, @NotNull final List<Part> parts) {
        this(frameWidth, frameHeight, 1, Foot.bottomCenter(frameWidth, frameHeight), List.of(), List.of(),
                bodyTypes, slots, parts, List.of(), List.of());
    }

    /**
     * Finds a slot.
     *
     * @param key the slot's key
     * @return the slot, or empty if the rig has none with that key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Slot> slot(@NotNull final String key) {
        return find(this.slots, Slot::key, key);
    }

    /**
     * Finds a part.
     *
     * @param id the part's id
     * @return the part, or empty if the rig has none with that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Part> part(@NotNull final String id) {
        return find(this.parts, Part::id, id);
    }

    /**
     * Finds a body.
     *
     * @param key the body's key
     * @return the body, or empty if the rig has none with that key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<BodyType> bodyType(@NotNull final String key) {
        return find(this.bodyTypes, BodyType::key, key);
    }

    /**
     * Finds a palette.
     *
     * @param key the palette's key
     * @return the palette, or empty if the rig has none with that key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Palette> palette(@NotNull final String key) {
        return find(this.palettes, Palette::key, key);
    }

    /**
     * Finds an animation.
     *
     * @param key the animation's key
     * @return the animation, or empty if the rig has none with that key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<Animation> animation(@NotNull final String key) {
        return find(this.animations, Animation::key, key);
    }

    /**
     * Returns the keys of the slots in the order a body draws them, bottom first: the slots its draw order names that
     * the rig has, then the rig's other slots in the rig's order. An unknown body draws the rig's order.
     *
     * @param bodyType the key of the body
     * @return the slot keys, each of the rig's slots once
     * @throws NullPointerException if {@code bodyType} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<String> drawOrder(@NotNull final String bodyType) {
        final Set<String> order = new LinkedHashSet<>();
        final Set<String> known = this.slots.stream().map(Slot::key).collect(Collectors.toSet());
        this.bodyType(bodyType).ifPresent(body -> body.drawOrder().stream().filter(known::contains)
                .forEach(order::add));
        this.slots.forEach(slot -> order.add(slot.key()));
        return List.copyOf(new ArrayList<>(order));
    }

    /**
     * Returns the number of frames a sheet of the rig holds: up to the end of the animation that ends last, and at
     * least one.
     *
     * @return the frame count
     */
    @Contract(pure = true)
    public long frameCount() {
        long count = 1;
        for (final Animation animation : this.animations) {
            count = Math.max(count, animation.end());
        }
        return count;
    }

    /**
     * Returns the width of a full sheet of the rig.
     *
     * @return {@code columns * frameWidth} pixels
     */
    @Contract(pure = true)
    public long sheetWidth() {
        return (long) this.columns * this.frameWidth;
    }

    /**
     * Returns the height of a full sheet of the rig: as many rows as {@link #frameCount()} needs.
     *
     * @return the height in pixels
     */
    @Contract(pure = true)
    public long sheetHeight() {
        return (this.frameCount() + this.columns - 1) / this.columns * this.frameHeight;
    }

    /**
     * Finds where a frame of an animation sits on a sheet of the rig.
     *
     * @param animation the key of the animation
     * @param direction the key of the direction
     * @param index     the frame of the animation, from 0
     * @return the frame, or empty if the rig has no such animation, the animation does not face the direction or the
     *         index is outside its frames
     * @throws NullPointerException if {@code animation} or {@code direction} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<FrameRect> frame(@NotNull final String animation, @NotNull final String direction,
                                     final int index) {
        Objects.requireNonNull(direction, "direction");
        return this.animation(animation).flatMap(found -> {
            final int facing = found.directions().indexOf(direction);
            if (facing < 0 || index < 0 || index >= found.frames()) {
                return Optional.empty();
            }
            final long number = found.first() + (long) facing * found.frames() + index;
            return Optional.of(new FrameRect(Math.toIntExact(number % this.columns * this.frameWidth),
                    Math.toIntExact(number / this.columns * this.frameHeight), this.frameWidth, this.frameHeight));
        });
    }

    /**
     * Finds an element by its key.
     *
     * @param elements the elements
     * @param key      the function reading an element's key
     * @param wanted   the key looked for
     * @param <T>      the element type
     * @return the element, or empty
     * @throws NullPointerException if {@code wanted} is {@code null}
     */
    @NotNull
    private static <T> Optional<T> find(@NotNull final List<T> elements, @NotNull final Function<T, String> key,
                                        @NotNull final String wanted) {
        Objects.requireNonNull(wanted, "wanted");
        return elements.stream().filter(element -> wanted.equals(key.apply(element))).findFirst();
    }
}
