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

package de.splatgames.parison.translation.table;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link TextHash}; the shared cases are in {@code contract/hashes.json}, checked by
 * {@link de.splatgames.parison.translation.WebContractTest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextHashTest {

    @Test
    @DisplayName("hashes the UTF-8 bytes as stored, without normalization")
    void hashesTheTextAsStored() {
        assertThat(TextHash.of("Fire!")).isEqualTo("685d84c2e78e8ec9");
        assertThat(TextHash.of("")).isEqualTo("e3b0c44298fc1c14");
        assertThat(TextHash.of("é")).isNotEqualTo(TextHash.of("é"));
        assertThat(TextHash.of("a\r\nb")).isNotEqualTo(TextHash.of("a\nb"));
        assertThat(TextHash.of("a\ud800b")).as("a lone surrogate is U+FFFD").isEqualTo(TextHash.of("a�b"));
    }

    @Test
    @DisplayName("tells hashes from other texts, and rejects null")
    void validatesHashes() {
        assertThat(TextHash.isValid("685d84c2e78e8ec9")).isTrue();
        assertThat(TextHash.isValid("685D84C2E78E8EC9")).isFalse();
        assertThat(TextHash.isValid("685d84c2e78e8ec")).isFalse();
        assertThat(TextHash.isValid("685d84c2e78e8ec90")).isFalse();
        assertThat(TextHash.isValid(TextHash.of("anything"))).isTrue();
        assertThatThrownBy(() -> TextHash.of(null)).isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> TextHash.isValid(null)).isInstanceOf(NullPointerException.class).hasMessage("text");
    }
}
