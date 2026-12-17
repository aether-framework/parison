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


package de.splatgames.parison.npc.appearance;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.appearance.Bake;
import de.splatgames.parison.npc.api.appearance.Baked;
import de.splatgames.parison.npc.api.appearance.Composition;
import de.splatgames.parison.npc.api.appearance.Layer;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.PartChoice;
import de.splatgames.parison.npc.api.reference.PartRef;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.BodyType;
import de.splatgames.parison.npc.api.rig.Color;
import de.splatgames.parison.npc.api.rig.Direction;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.Palette;
import de.splatgames.parison.npc.api.rig.Part;
import de.splatgames.parison.npc.api.rig.Ramp;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.npc.api.rig.Slot;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.LongStream;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks on random rigs and looks that baking a look is deterministic, draws exactly the draw list, leaves the part
 * sheets it reads untouched and hands its result back instead of storing it anywhere.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BakeDeterminismTest {

    /**
     * The rig document every random look points at.
     */
    private static final String RIG = "01900000-0000-7000-8000-0000000000aa";

    /**
     * The colors random sheets are painted in, so that recolors hit.
     */
    private static final int[] PAINT = {0x806040, 0xf0c090, 0xc08060, 0x112233, 0xffffff};

    /**
     * Lists the seeds.
     *
     * @return the seeds the gate runs
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 301).toArray());
    }

    /**
     * Bakes a random look twice and checks the result against an independent composition of its draw list.
     *
     * @param seed the seed
     * @throws IOException if the PNG cannot be read back
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void bakeIsDeterministic(final long seed) throws IOException {
        final Random random = new Random(seed);
        final Map<AssetRef, BufferedImage> sheets = new HashMap<>();
        final RigContent rig = rig(random, sheets);
        final Look look = look(random, rig);
        final Map<AssetRef, int[]> before = new HashMap<>();
        sheets.forEach((ref, image) -> before.put(ref, pixels(image)));
        final List<AssetRef> reads = new ArrayList<>();
        final Function<AssetRef, Optional<BufferedImage>> reader = ref -> {
            reads.add(ref);
            return Optional.ofNullable(sheets.get(ref));
        };

        final Baked first = Bake.sheet(rig, look, reader);
        assertThat(reads).as("each sheet read once per bake").doesNotHaveDuplicates();
        final Baked second = Bake.sheet(rig, look, reader);

        assertThat(first.png()).as("seed %d", seed).isEqualTo(second.png());
        assertThat(first.image().getWidth()).isEqualTo(Math.toIntExact(rig.sheetWidth()));
        assertThat(first.image().getHeight()).isEqualTo(Math.toIntExact(rig.sheetHeight()));
        final int[] expected = oracle(rig, look, sheets);
        assertThat(pixels(first.image())).as("seed %d", seed).isEqualTo(expected);
        assertThat(pixels(ImageIO.read(new ByteArrayInputStream(first.png())))).as("seed %d png", seed)
                .isEqualTo(expected);
        assertThat(first.missing()).isEmpty();
        sheets.forEach((ref, image) -> assertThat(pixels(image)).as("sheet left as it was")
                .isEqualTo(before.get(ref)));
    }

    @Test
    @DisplayName("a sheet that cannot be read is listed as missing and the other layers are still drawn")
    void missingSheetReported() {
        final Random random = new Random(11);
        final Map<AssetRef, BufferedImage> sheets = new HashMap<>();
        final RigContent rig = rig(random, sheets);
        Look look = look(random, rig);
        while (Composition.layers(rig, look).size() < 2) {
            look = look(random, rig);
        }
        final List<Layer> layers = Composition.layers(rig, look);
        final AssetRef gone = layers.getFirst().sheet();
        final Map<AssetRef, BufferedImage> rest = new HashMap<>(sheets);
        rest.remove(gone);
        final Baked baked = Bake.sheet(rig, look, ref -> Optional.ofNullable(rest.get(ref)));
        assertThat(baked.missing()).containsExactly(gone);
        assertThat(pixels(baked.image())).isEqualTo(oracle(rig, look, rest));
    }

    @Test
    @DisplayName("each call hands back a fresh image, so changing one never changes another bake")
    void freshImages() {
        final Random random = new Random(5);
        final Map<AssetRef, BufferedImage> sheets = new HashMap<>();
        final RigContent rig = rig(random, sheets);
        final Look look = look(random, rig);
        final Baked baked = Bake.sheet(rig, look, ref -> Optional.ofNullable(sheets.get(ref)));
        final byte[] png = baked.png();
        baked.image().setRGB(0, 0, 0x12345678);
        assertThat(baked.png()).isEqualTo(png);
        assertThat(Bake.sheet(rig, look, ref -> Optional.ofNullable(sheets.get(ref))).png()).isEqualTo(png);
    }

    /**
     * Makes a small random rig with random part sheets, some smaller and some larger than a full sheet.
     *
     * @param random the random source
     * @param sheets receives the part sheets
     * @return the rig
     */
    @NotNull
    private static RigContent rig(@NotNull final Random random, @NotNull final Map<AssetRef, BufferedImage> sheets) {
        final int width = 1 + random.nextInt(4);
        final int height = 1 + random.nextInt(4);
        final int columns = 1 + random.nextInt(3);
        final int frames = 1 + random.nextInt(3);
        final List<String> directions = random.nextBoolean() ? List.of("down") : List.of("down", "up");
        final List<Integer> durations = new ArrayList<>();
        for (int index = 0; index < frames; index++) {
            durations.add(100);
        }
        final Animation walk = new Animation("walk", "Walk", random.nextInt(3), frames, durations, directions, true);
        final List<Slot> slots = List.of(new Slot("base", "Base", true), new Slot("hair", "Hair"),
                new Slot("hat", "Hat"));
        final List<Palette> palettes = List.of(
                new Palette("skin", "Skin", List.of(new Color(0xf0c090), new Color(0xc08060)),
                        List.of(new Ramp("dark", "Dark", List.of(new Color(0x8a5a3a), new Color(0x5a3a20))))),
                new Palette("hair", "Hair", List.of(new Color(0x806040)),
                        List.of(new Ramp("red", "Red", List.of(new Color(0xc03020))))));
        final long sheetWidth = (long) columns * width;
        final long sheetHeight = (2L + (long) frames * directions.size() + columns - 1) / columns * height;
        final List<Part> parts = new ArrayList<>();
        for (final Slot slot : slots) {
            for (int index = 0; index < 2; index++) {
                final AssetRef sheet = AssetRef.of(new UUID(random.nextLong(), random.nextLong()));
                sheets.put(sheet, image(random, (int) sheetWidth + random.nextInt(3) - 1,
                        (int) sheetHeight + random.nextInt(3) - 1));
                parts.add(new Part(stableId(random), slot.key(), slot.name() + " " + index, sheet, List.of(),
                        random.nextBoolean() ? List.of("skin") : List.of("hair"), Optional.empty(), Optional.empty()));
            }
        }
        return new RigContent(width, height, columns, new Foot(0, 0, 1, 1),
                directions.stream().map(key -> new Direction(key, key)).toList(), List.of(walk),
                List.of(new BodyType("slim", "Slim", random.nextBoolean() ? List.of() : List.of("hat", "base"))),
                slots, parts, List.of(), palettes);
    }

    /**
     * Dresses a random look from the rig's parts.
     *
     * @param random the random source
     * @param rig    the rig
     * @return the look
     */
    @NotNull
    private static Look look(@NotNull final Random random, @NotNull final RigContent rig) {
        final Map<String, PartChoice> parts = new LinkedHashMap<>();
        for (final Part part : rig.parts()) {
            if (random.nextInt(3) > 0) {
                parts.put(part.slot(), new PartChoice(PartRef.of(RIG, part.id())));
            }
        }
        final Map<String, String> recolors = new LinkedHashMap<>();
        if (random.nextBoolean()) {
            recolors.put("skin", "dark");
        }
        if (random.nextBoolean()) {
            recolors.put("hair", "red");
        }
        return new Look.Layered(RigRef.of(RIG), "slim", parts, false, recolors);
    }

    /**
     * Composes the draw list independently of the bake: recolor each sheet, then lay it over the canvas.
     *
     * @param rig    the rig
     * @param look   the look
     * @param sheets the sheets that can be read
     * @return the pixels of the expected sheet, alpha highest
     */
    @NotNull
    private static int[] oracle(@NotNull final RigContent rig, @NotNull final Look look,
                                @NotNull final Map<AssetRef, BufferedImage> sheets) {
        final int width = Math.toIntExact(rig.sheetWidth());
        final int height = Math.toIntExact(rig.sheetHeight());
        final int[] canvas = new int[width * height];
        for (final Layer layer : Composition.layers(rig, look)) {
            final BufferedImage sheet = sheets.get(layer.sheet());
            if (sheet == null) {
                continue;
            }
            for (int y = 0; y < Math.min(height, sheet.getHeight()); y++) {
                for (int x = 0; x < Math.min(width, sheet.getWidth()); x++) {
                    int pixel = sheet.getRGB(x, y);
                    final int alpha = pixel >>> 24;
                    final Color to = layer.recolor().get(new Color(pixel & 0xFFFFFF));
                    if (alpha > 0 && to != null) {
                        pixel = alpha << 24 | to.rgb();
                    }
                    canvas[y * width + x] = over(canvas[y * width + x], pixel);
                }
            }
        }
        return canvas;
    }

    /**
     * Lays one pixel over another: straight alpha, rounded as the shared cases spell it out.
     *
     * @param below the pixel below
     * @param above the pixel above
     * @return the result
     */
    private static int over(final int below, final int above) {
        final int sa = above >>> 24;
        final int da = below >>> 24;
        final int rest = da * (255 - sa);
        final int total = sa * 255 + rest;
        if (total == 0) {
            return 0;
        }
        int result = ((total + 127) / 255) << 24;
        for (int shift = 16; shift >= 0; shift -= 8) {
            final int channel = (((above >>> shift) & 0xFF) * sa * 255 + ((below >>> shift) & 0xFF) * rest + total / 2)
                    / total;
            result |= channel << shift;
        }
        return result;
    }

    /**
     * Paints a random image in the rig's palette colors and random opacities.
     *
     * @param random the random source
     * @param width  the width, at least 1
     * @param height the height, at least 1
     * @return the image
     */
    @NotNull
    private static BufferedImage image(@NotNull final Random random, final int width, final int height) {
        final BufferedImage image = new BufferedImage(Math.max(1, width), Math.max(1, height),
                BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                final int alpha = switch (random.nextInt(4)) {
                    case 0 -> 0;
                    case 1 -> 255;
                    default -> random.nextInt(256);
                };
                image.setRGB(x, y, alpha << 24 | (random.nextInt(3) == 0 ? random.nextInt(0x1000000)
                        : PAINT[random.nextInt(PAINT.length)]));
            }
        }
        return image;
    }

    /**
     * Reads every pixel of an image.
     *
     * @param image the image
     * @return its pixels, row by row, alpha highest
     */
    @NotNull
    private static int[] pixels(@NotNull final BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    /**
     * Makes a random stable id.
     *
     * @param random the random source
     * @return the id
     */
    @NotNull
    private static String stableId(@NotNull final Random random) {
        return String.format("%08x-%04x-7%03x-8%03x-%012x", random.nextInt() & 0xFFFFFFFFL, random.nextInt(0x10000),
                random.nextInt(0x1000), random.nextInt(0x1000), random.nextLong() & 0xFFFFFFFFFFFFL);
    }
}
