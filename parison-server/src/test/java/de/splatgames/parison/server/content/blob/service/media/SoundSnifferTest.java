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
package de.splatgames.parison.server.content.blob.service.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tells sounds from other content by their bytes and reads their length, keeps whatever does not check out as a plain
 * file, and refuses only a sound that is too long.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SoundSnifferTest {

    @Test
    @DisplayName("reads the length of a WAV, an Ogg Vorbis, an Ogg Opus and an MP3")
    void readsEachFormat() throws IOException {
        assertThat(sniff(Sounds.wav(8_000, 1_500))).isEqualTo(MediaInfo.sound("audio/wav", 1_500));
        assertThat(sniff(Sounds.wav(3, 2, 48_000, 32, 384_000, new byte[384_000])))
                .isEqualTo(MediaInfo.sound("audio/wav", 1_000));
        assertThat(sniff(Sounds.vorbis(44_100, 88_200))).isEqualTo(MediaInfo.sound("audio/ogg", 2_000));
        assertThat(sniff(Sounds.opus(312, 48_312))).isEqualTo(MediaInfo.sound("audio/ogg", 1_000));
        assertThat(sniff(Sounds.mp3(100))).isEqualTo(MediaInfo.sound("audio/mpeg", 2_612));
        assertThat(sniff(Sounds.mp3(100)).isSound()).isTrue();
        assertThat(sniff(Sounds.mp3(100)).isImage()).isFalse();
    }

    @Test
    @DisplayName("reads files as recorders and encoders write them: no size known yet, tags, a cut last frame")
    void readsWhatProgramsWrite() throws IOException {
        // A recorder that could not go back to write the sizes leaves them at zero or at the largest number.
        assertThat(sniff(Sounds.wav(1, 1, 8_000, 8, -1, new byte[8_000])).durationMs()).isEqualTo(1_000);
        assertThat(sniff(Sounds.wav(1, 1, 8_000, 8, 0, new byte[8_000])).durationMs()).isEqualTo(1_000);
        final byte[] closing = Arrays.copyOf(Sounds.ascii("TAGWaltz"), 128);
        assertThat(sniff(Sounds.concat(Sounds.tag("x".repeat(700)), Sounds.mp3(100), closing)).durationMs())
                .isEqualTo(2_612);
        assertThat(sniff(Arrays.copyOf(Sounds.mp3(101), 417 * 100 + 50)).durationMs()).isEqualTo(2_612);
        // The first frame of many encoders only describes the file and is never heard.
        final byte[] described = Sounds.mp3(101);
        System.arraycopy(Sounds.ascii("Info"), 0, described, 36, 4);
        assertThat(sniff(described).durationMs()).isEqualTo(2_612);
    }

    @Test
    @DisplayName("what does not check out as a sound is a plain file, never refused")
    void keepsTheRestAsPlainFiles() throws IOException {
        final byte[] wav = Sounds.wav(8_000, 1_000);
        final byte[] ogg = Sounds.vorbis(44_100, 88_200);
        final Map<String, byte[]> plain = Map.ofEntries(
                Map.entry("markup in the tag", Sounds.concat(Sounds.tag("<script>alert(1)</script>"), Sounds.mp3(9))),
                Map.entry("markup in an unknown chunk", Sounds.concat(Arrays.copyOf(wav, 12),
                        Sounds.ascii("note\6\0\0\0<html>"), Arrays.copyOfRange(wav, 12, wav.length))),
                Map.entry("an archive at the end", Sounds.concat(Sounds.mp3(9), Images.zip())),
                Map.entry("more after the WAV", Sounds.concat(wav, Sounds.ascii("more than one byte"))),
                Map.entry("more after the Ogg", Sounds.concat(ogg, new byte[40])),
                Map.entry("more after the MP3", Sounds.concat(Sounds.mp3(9), Sounds.ascii("and some text"))),
                Map.entry("two frames are no MP3 yet", Sounds.mp3(2)),
                Map.entry("a WAV without data", Arrays.copyOf(wav, 36)),
                Map.entry("a WAV without a sample", Sounds.wav(8_000, 0)),
                Map.entry("a compressed WAV", Sounds.wav(0x55, 1, 8_000, 8, 80, new byte[80])),
                Map.entry("a WAV without a rate", Sounds.wav(1, 1, 0, 8, 80, new byte[80])),
                Map.entry("a WAV without channels", Sounds.wav(1, 0, 8_000, 8, 80, new byte[80])),
                Map.entry("a cut Ogg", Arrays.copyOf(ogg, ogg.length - 1)),
                Map.entry("two streams at once", Sounds.concat(ogg, Sounds.page(0, 99_999, 8, new byte[5]))),
                Map.entry("an Ogg of something else", Sounds.page(2, 0, 1, Sounds.ascii("\u0080theora..........."))),
                Map.entry("an Ogg that ends before it starts", Sounds.vorbis(44_100, -20)));
        for (final Map.Entry<String, byte[]> entry : plain.entrySet()) {
            assertThat(sniff(entry.getValue())).as(entry.getKey()).isEqualTo(MediaInfo.UNKNOWN);
        }
    }

    @Test
    @DisplayName("a sound of exactly the longest length passes, and a longer one is refused by what it claims")
    void holdsSoundsToTheLongestLength() throws IOException {
        final long most = 48_000L * SoundSniffer.MAX_DURATION_MS / 1_000;
        assertThat(sniff(Sounds.opus(0, most)).durationMs()).isEqualTo(SoundSniffer.MAX_DURATION_MS);
        for (final long samples : List.of(most + 48, Long.MAX_VALUE)) {
            assertThatThrownBy(() -> sniff(Sounds.opus(0, samples))).isInstanceOfSatisfying(ApiException.class,
                    refusal -> {
                        assertThat(refusal.type()).isEqualTo(ProblemType.SOUND_TOO_LONG);
                        assertThat(refusal.status().value()).isEqualTo(422);
                        assertThat(refusal.getMessage()).contains("60 minutes");
                    });
        }
    }

    @Test
    @DisplayName("damaged and random content is a plain file, a sound within the limit, or too long")
    void neverFailsOtherwise() throws IOException {
        final Random random = new Random(20_261_213L);
        final List<byte[]> seeds = List.of(Sounds.wav(8_000, 20), Sounds.vorbis(44_100, 88_200),
                Sounds.opus(312, 48_312), Sounds.mp3(5), Sounds.concat(Sounds.tag("name"), Sounds.mp3(4)));
        int sounds = 0;
        for (int round = 0; round < 5_000; round++) {
            byte[] data = seeds.get(round % seeds.size()).clone();
            for (int flip = 0; flip < 1 + random.nextInt(4); flip++) {
                // Most damage goes into the first bytes, where the headers are.
                final int bound = random.nextBoolean() ? Math.min(60, data.length) : data.length;
                data[random.nextInt(bound)] = (byte) random.nextInt(256);
            }
            if (round % 5 == 4) {
                data = Arrays.copyOf(data, random.nextInt(data.length));
            }
            try {
                final MediaInfo info = sniff(data);
                if (info.isSound()) {
                    sounds++;
                    assertThat(info.durationMs()).isBetween(1, SoundSniffer.MAX_DURATION_MS);
                } else {
                    assertThat(info).isEqualTo(MediaInfo.UNKNOWN);
                }
            } catch (final ApiException refused) {
                assertThat(refused.type()).isEqualTo(ProblemType.SOUND_TOO_LONG);
            }
        }
        assertThat(sounds).as("enough of the damaged files are still sounds").isGreaterThan(500);
    }

    /**
     * Sniffs content the way an upload does.
     *
     * @param data the content
     * @return what it is
     * @throws IOException never, for bytes in memory
     */
    @NotNull
    private static MediaInfo sniff(@NotNull final byte[] data) throws IOException {
        return MediaSniffer.sniff(() -> new ByteArrayInputStream(data), data.length, FileLimits.DEFAULTS);
    }
}
