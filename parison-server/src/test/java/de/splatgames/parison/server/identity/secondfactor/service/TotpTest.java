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

package de.splatgames.parison.server.identity.secondfactor.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks the one-time passwords against the test vectors of RFC 6238 (appendix B, HMAC-SHA-1) and the Base32
 * encoding against the vectors of RFC 4648 (section 10).
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TotpTest {

    /**
     * The SHA-1 secret of RFC 6238's test vectors: the ASCII text {@code 12345678901234567890}.
     */
    private static final byte[] SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @ParameterizedTest(name = "at {0} seconds the code is {1}")
    @CsvSource({
            "59, 94287082",
            "1111111109, 07081804",
            "1111111111, 14050471",
            "1234567890, 89005924",
            "2000000000, 69279037",
            "20000000000, 65353130"
    })
    @DisplayName("eight-digit codes match RFC 6238, and the six-digit codes are their last six digits")
    void matchesTheRfcVectors(final long seconds, @NotNull final String expected) {
        final long step = Totp.step(Instant.ofEpochSecond(seconds));

        assertThat(Totp.code(SECRET, step, 8)).isEqualTo(expected);
        assertThat(Totp.code(SECRET, step)).isEqualTo(expected.substring(2));
    }

    @Test
    @DisplayName("a code of the step before, now or after matches and names its step; others do not")
    void acceptsOneStepOfDrift() {
        final Instant now = Instant.ofEpochSecond(1_234_567_890L);
        final long step = Totp.step(now);

        assertThat(Totp.match(SECRET, Totp.code(SECRET, step - 1), now)).hasValue(step - 1);
        assertThat(Totp.match(SECRET, Totp.code(SECRET, step), now)).hasValue(step);
        assertThat(Totp.match(SECRET, Totp.code(SECRET, step + 1), now)).hasValue(step + 1);
        assertThat(Totp.match(SECRET, Totp.code(SECRET, step - 2), now)).isEmpty();
        assertThat(Totp.match(SECRET, Totp.code(SECRET, step + 2), now)).isEmpty();
    }

    @Test
    @DisplayName("spaces in a typed code are ignored; letters, wrong lengths and empty text never match")
    void readsTypedCodes() {
        final Instant now = Instant.ofEpochSecond(59);
        final String code = Totp.code(SECRET, Totp.step(now));

        assertThat(Totp.match(SECRET, code.substring(0, 3) + " " + code.substring(3), now)).isPresent();
        assertThat(Totp.match(SECRET, "", now)).isEmpty();
        assertThat(Totp.match(SECRET, code + "0", now)).isEmpty();
        assertThat(Totp.match(SECRET, "28708a", now)).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" is \"{1}\"")
    @CsvSource({
            "'', ''",
            "f, MY",
            "fo, MZXQ",
            "foo, MZXW6",
            "foob, MZXW6YQ",
            "fooba, MZXW6YTB",
            "foobar, MZXW6YTBOI"
    })
    @DisplayName("Base32 matches RFC 4648 without padding, and decodes back")
    void encodesBase32(@NotNull final String text, @NotNull final String expected) {
        final byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);

        assertThat(Totp.base32(bytes)).isEqualTo(expected);
        assertThat(Totp.fromBase32(expected)).isEqualTo(bytes);
        assertThat(Totp.fromBase32(expected.toLowerCase(Locale.ROOT) + "====")).isEqualTo(bytes);
    }

    @Test
    @DisplayName("a new secret has 160 bits and survives Base32 with grouping spaces")
    void makesSecrets() {
        final byte[] secret = Totp.newSecret();
        final String text = Totp.base32(secret);

        assertThat(secret).hasSize(20);
        assertThat(text).hasSize(32);
        assertThat(Totp.fromBase32(text.replaceAll("(.{4})", "$1 "))).isEqualTo(secret);
        assertThatThrownBy(() -> Totp.fromBase32("ABC1")).isInstanceOf(IllegalArgumentException.class);
    }
}
