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

package de.splatgames.parison.module.api.media;

import static de.splatgames.parison.module.api.media.Videos.box;
import static de.splatgames.parison.module.api.media.Videos.concat;
import static de.splatgames.parison.module.api.media.Videos.element;
import static de.splatgames.parison.module.api.media.Videos.info;
import static de.splatgames.parison.module.api.media.Videos.mp4;
import static de.splatgames.parison.module.api.media.Videos.mvhd;
import static de.splatgames.parison.module.api.media.Videos.track;
import static de.splatgames.parison.module.api.media.Videos.tracks;
import static de.splatgames.parison.module.api.media.Videos.trak;
import static de.splatgames.parison.module.api.media.Videos.webm;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the check of clip files: WebM and MP4 by content, one silent video track, sizes, durations, posters, and
 * reading every variant of a clip together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ClipTest {

    /**
     * A clip in the owner's language and the light theme only.
     */
    private static final ClipDefinition PLAIN = new ClipDefinition("animate", LocalizedText.of("Water that moves"),
            LocalizedText.of("The pointer adds two frames and presses Play."), false, List.of());

    /**
     * Its only variant.
     */
    private static final ScreenshotDefinition.Variant LIGHT = new ScreenshotDefinition.Variant(null, false);

    /**
     * A valid poster.
     */
    private static final byte[] POSTER = Pictures.png(1440, 900);

    @Test
    @DisplayName("a WebM of one VP9 track is read for its size and duration")
    void readsWebm() {
        final Clip clip = Clip.check(PLAIN, LIGHT, Clip.Format.WEBM, webm(1440, 900, 9500), Screenshot.Format.PNG,
                POSTER);

        assertThat(clip.width()).isEqualTo(1440);
        assertThat(clip.height()).isEqualTo(900);
        assertThat(clip.durationMillis()).isEqualTo(9500);
        assertThat(clip.entry()).isEqualTo("META-INF/parison/clips/animate.webm");
        assertThat(clip.posterEntry()).isEqualTo("META-INF/parison/clips/animate.poster.png");
        assertThat(clip.posterBytes()).isEqualTo(POSTER);
        assertThat(clip.toString()).isEqualTo("Clip[META-INF/parison/clips/animate.webm 1440x900 9.5 s]");
    }

    @Test
    @DisplayName("an MP4 of one H.264 track is read for its size and duration")
    void readsMp4() {
        final Clip clip = Clip.check(PLAIN, LIGHT, Clip.Format.MP4, mp4(1280, 800, 20_000), Screenshot.Format.PNG,
                POSTER);

        assertThat(clip.width()).isEqualTo(1280);
        assertThat(clip.height()).isEqualTo(800);
        assertThat(clip.durationMillis()).isEqualTo(20_000);
        assertThat(clip.format().mediaType()).isEqualTo("video/mp4");
    }

    @Test
    @DisplayName("a clip has no sound and no second track")
    void refusesSound() {
        assertThat(refusal(Clip.Format.WEBM, webm(info(5000), tracks(track(1, "V_VP9", 1440, 900),
                track(2, "A_OPUS", 0, 0))))).isEqualTo("The clip META-INF/parison/clips/animate.webm has 2 tracks; a "
                + "clip has one video track and no sound");
        assertThat(refusal(Clip.Format.WEBM, webm(info(5000), tracks(track(2, "A_OPUS", 0, 0)))))
                .isEqualTo("The clip META-INF/parison/clips/animate.webm has a track that is no video; a clip has one "
                        + "video track and no sound");
        assertThat(refusal(Clip.Format.MP4, mp4(box("moov", concat(mvhd(5000), trak("vide", "avc1", 1440, 900),
                trak("soun", "mp4a", 0, 0)))))).isEqualTo("The clip META-INF/parison/clips/animate.mp4 has 2 tracks; "
                + "a clip has one video track and no sound");
        assertThat(refusal(Clip.Format.MP4, mp4(box("moov", concat(mvhd(5000), trak("soun", "mp4a", 1440, 900))))))
                .isEqualTo("The clip META-INF/parison/clips/animate.mp4 has a track that is no video; a clip has one "
                        + "video track and no sound");
    }

    @Test
    @DisplayName("a clip uses a codec every browser plays")
    void refusesOtherCodecs() {
        assertThat(refusal(Clip.Format.WEBM, webm(info(5000), tracks(track(1, "V_THEORA", 1440, 900)))))
                .isEqualTo("The clip META-INF/parison/clips/animate.webm uses the codec V_THEORA; a WebM clip uses "
                        + "VP8, VP9 or AV1");
        assertThat(refusal(Clip.Format.MP4, mp4(box("moov", concat(mvhd(5000), trak("vide", "hvc1", 1440, 900))))))
                .isEqualTo("The clip META-INF/parison/clips/animate.mp4 uses the codec hvc1; an MP4 clip uses H.264 "
                        + "or AV1");
    }

    @Test
    @DisplayName("a clip is 16:10, 1280 to 1920 pixels wide, at most 20 seconds and 6 MiB")
    void keepsTheLimits() {
        assertThat(refusal(Clip.Format.WEBM, webm(1920, 1080, 5000))).isEqualTo("The clip "
                + "META-INF/parison/clips/animate.webm is 1920 by 1080 pixels; every clip is 16:10, so at 1920 pixels "
                + "wide it is 1200 pixels high");
        assertThat(refusal(Clip.Format.WEBM, webm(1024, 640, 5000))).isEqualTo("The clip "
                + "META-INF/parison/clips/animate.webm is 1024 by 640 pixels; a clip is 1280 to 1920 pixels wide, for "
                + "example 1440 by 900");
        assertThat(refusal(Clip.Format.WEBM, webm(1440, 900, 20_001))).isEqualTo("The clip "
                + "META-INF/parison/clips/animate.webm is 20.001 seconds long; a clip is at most 20 seconds, so show "
                + "one gesture");
        assertThat(refusal(Clip.Format.WEBM, webm(info(-1), tracks(track(1, "V_VP9", 1440, 900))))).isEqualTo(
                "The clip META-INF/parison/clips/animate.webm has no duration; write the duration into the file, which "
                        + "some recorders leave out");
        final byte[] big = Arrays.copyOf(webm(1440, 900, 5000), Clip.MAX_BYTES + 1);
        assertThat(refusal(Clip.Format.WEBM, big)).isEqualTo("The clip META-INF/parison/clips/animate.webm is "
                + (Clip.MAX_BYTES + 1) + " bytes; a clip has at most 6291456 bytes, so make it shorter or encode it "
                + "at a lower bit rate");
        assertThat(Clip.check(PLAIN, LIGHT, Clip.Format.WEBM, webm(1440, 901, 5000), Screenshot.Format.PNG, POSTER)
                .height()).isEqualTo(901);
    }

    @Test
    @DisplayName("a clip is checked by its content and its structure")
    void readsTheContent() {
        assertThat(refusal(Clip.Format.MP4, webm(1440, 900, 5000))).isEqualTo("The clip "
                + "META-INF/parison/clips/animate.mp4 is a WebM file; name it .webm");
        assertThat(refusal(Clip.Format.WEBM, Pictures.png(1440, 900))).isEqualTo("The clip "
                + "META-INF/parison/clips/animate.webm is neither a WebM nor an MP4 file; save it in one of these "
                + "formats");
        assertThat(refusal(Clip.Format.MP4, mp4(box("free", new byte[8])))).isEqualTo("The clip "
                + "META-INF/parison/clips/animate.mp4 has no moov box; save it with its index, for example as a "
                + "fast-start MP4");
        final byte[] cut = webm(1440, 900, 5000);
        assertThat(refusal(Clip.Format.WEBM, Arrays.copyOf(cut, 60))).startsWith("The clip "
                + "META-INF/parison/clips/animate.webm has");
        final byte[] unknown = webm(new byte[] {0x15, 0x49, (byte) 0xA9, 0x66, (byte) 0xFF}, tracks(track(1,
                "V_VP9", 1440, 900)));
        assertThat(refusal(Clip.Format.WEBM, unknown)).isEqualTo("The clip META-INF/parison/clips/animate.webm has an "
                + "element of unknown size before its first cluster");
        final byte[] matroska = webm(1440, 900, 5000);
        final int at = indexOf(matroska, "webm".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        matroska[at] = 'x';
        assertThat(refusal(Clip.Format.WEBM, matroska)).isEqualTo("The clip META-INF/parison/clips/animate.webm is a "
                + "Matroska file of the type xebm; save it as WebM");
        assertThat(refusal(Clip.Format.WEBM, webm(info(5000), element(0x1654AE6BL, new byte[0])))).isEqualTo(
                "The clip META-INF/parison/clips/animate.webm has 0 tracks; a clip has one video track and no sound");
    }

    @Test
    @DisplayName("the poster is a still picture by the rules of a screenshot")
    void checksThePoster() {
        assertThatThrownBy(() -> Clip.check(PLAIN, LIGHT, Clip.Format.WEBM, webm(1440, 900, 5000),
                Screenshot.Format.PNG, Pictures.png(1024, 640))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The screenshot META-INF/parison/clips/animate.poster.png is 1024 by 640 pixels; a "
                        + "screenshot is 1200 to 2880 pixels wide, for example 1440 by 900 or 2880 by 1800");
    }

    @Test
    @DisplayName("every variant has one clip file and one poster of the same size, within the budget")
    void readsEveryVariant() {
        final ClipDefinition both = new ClipDefinition("animate", LocalizedText.of("Water that moves"),
                LocalizedText.of("The pointer adds two frames and presses Play."), true, List.of("de"));
        final Map<String, byte[]> files = new HashMap<>();
        for (final ScreenshotDefinition.Variant variant : both.variants()) {
            files.put(both.entry(variant, Clip.Format.WEBM), webm(1440, 900, 5000));
            files.put(both.posterEntry(variant, Screenshot.Format.PNG), POSTER);
        }
        final Clip.Files fine = Clip.checkFiles(List.of(both), files::get);
        assertThat(fine.problems()).isEmpty();
        assertThat(fine.checked().get("animate")).extracting(Clip::entry).containsExactly(
                "META-INF/parison/clips/animate.webm", "META-INF/parison/clips/animate.dark.webm",
                "META-INF/parison/clips/animate.de.webm", "META-INF/parison/clips/animate.de.dark.webm");

        final Map<String, byte[]> broken = new HashMap<>(files);
        broken.put("META-INF/parison/clips/animate.de.mp4", mp4(1440, 900, 5000));
        broken.remove("META-INF/parison/clips/animate.dark.poster.png");
        broken.put("META-INF/parison/clips/animate.de.dark.webm", webm(1280, 800, 5000));
        final Clip.Files refused = Clip.checkFiles(List.of(both), broken::get);
        assertThat(refused.checked()).isEmpty();
        assertThat(refused.problems()).containsExactly(
                "The clip animate has no poster for its variant dark; put "
                        + "META-INF/parison/clips/animate.dark.poster.webp, a still of the clip, into the jar",
                "The clip animate has both META-INF/parison/clips/animate.de.webm and "
                        + "META-INF/parison/clips/animate.de.mp4; keep one",
                "The clip META-INF/parison/clips/animate.de.dark.webm is 1280 by 800 pixels, but "
                        + "META-INF/parison/clips/animate.webm is 1440 by 900; record every variant at the same size");

        final Map<String, byte[]> missing = new HashMap<>();
        assertThat(Clip.checkFiles(List.of(PLAIN), missing::get).problems()).containsExactly("The clip animate has "
                + "no file for its variant light; put META-INF/parison/clips/animate.webm or "
                + "META-INF/parison/clips/animate.mp4 into the jar");
    }

    @Test
    @DisplayName("all clips of an owner have at most 48 MiB together")
    void keepsTheBudget() {
        final byte[] large = Arrays.copyOf(webm(1440, 900, 5000), 5 * 1024 * 1024);
        final java.util.ArrayList<ClipDefinition> clips = new java.util.ArrayList<>();
        final Map<String, byte[]> files = new HashMap<>();
        for (int index = 0; index < 10; index++) {
            final ClipDefinition clip = new ClipDefinition("clip-" + index, LocalizedText.of("A clip"),
                    LocalizedText.of("It plays."), false, List.of());
            clips.add(clip);
            files.put(clip.entry(LIGHT, Clip.Format.WEBM), large);
            files.put(clip.posterEntry(LIGHT, Screenshot.Format.PNG), POSTER);
        }
        final Clip.Files checked = Clip.checkFiles(clips, files::get);
        assertThat(checked.checked()).hasSize(9);
        assertThat(checked.problems()).singleElement().asString().startsWith("The clip clip-9 would bring the clips "
                + "to ");
    }

    @Test
    @DisplayName("null arguments are refused")
    void refusesNull() {
        assertThatThrownBy(() -> Clip.check(PLAIN, LIGHT, Clip.Format.WEBM, null, Screenshot.Format.PNG, POSTER))
                .isInstanceOf(NullPointerException.class).hasMessage("content");
        assertThatThrownBy(() -> Clip.checkFiles(List.of(PLAIN), null))
                .isInstanceOf(NullPointerException.class).hasMessage("files");
        assertThatThrownBy(() -> Clip.Format.of(null)).isInstanceOf(NullPointerException.class);
    }

    @FuzzTest(maxDuration = "30s")
    void checkingNeverFailsOtherwiseAndKeepsTheLimits(@NotNull final byte[] data) {
        final Clip.Format format = Clip.Format.of(data);
        final Clip clip;
        try {
            clip = Clip.check(PLAIN, LIGHT, format == null ? Clip.Format.WEBM : format, data, Screenshot.Format.PNG,
                    POSTER);
        } catch (final IllegalArgumentException refused) {
            assertThat(refused.getMessage()).startsWith("The clip META-INF/parison/clips/animate.");
            return;
        }
        assertThat(clip.format()).isEqualTo(format);
        assertThat(clip.width()).isBetween(Clip.MIN_WIDTH, Clip.MAX_WIDTH);
        assertThat(clip.durationMillis()).isBetween(1L, Clip.MAX_SECONDS * 1000L);
        assertThat(clip.bytes()).isEqualTo(data);
    }

    /**
     * Returns the message with which a clip file is refused, with a valid poster.
     *
     * @param format  the format its name says
     * @param content the file
     * @return the message
     */
    @NotNull
    private static String refusal(@NotNull final Clip.Format format, @NotNull final byte[] content) {
        try {
            Clip.check(PLAIN, LIGHT, format, content, Screenshot.Format.PNG, POSTER);
        } catch (final IllegalArgumentException refused) {
            return String.valueOf(refused.getMessage());
        }
        throw new AssertionError("The clip was accepted");
    }

    /**
     * Finds bytes in bytes.
     *
     * @param haystack the bytes to search
     * @param needle   the bytes to find
     * @return the first position, or {@code -1}
     */
    private static int indexOf(@NotNull final byte[] haystack, @NotNull final byte[] needle) {
        for (int index = 0; index + needle.length <= haystack.length; index++) {
            if (Arrays.equals(haystack, index, index + needle.length, needle, 0, needle.length)) {
                return index;
            }
        }
        return -1;
    }
}
