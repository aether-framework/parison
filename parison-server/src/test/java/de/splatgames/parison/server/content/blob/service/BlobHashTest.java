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

package de.splatgames.parison.server.content.blob.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Accepts exactly 64 lower-case hexadecimal digits as a content hash, so a hash is always safe as a file name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BlobHashTest {

    @Test
    @DisplayName("takes a digest of 32 bytes and 64 lower-case hexadecimal digits, and nothing else")
    void acceptsOnlyHashes() {
        final String hex = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

        assertThat(new BlobHash(hex).toString()).isEqualTo(hex);
        assertThat(BlobHash.of(new byte[32]).hex()).isEqualTo("0".repeat(64));
        assertThat(BlobHash.tryParse(hex)).isEqualTo(new BlobHash(hex));
        assertThat(BlobHash.tryParse(hex.toUpperCase(Locale.ROOT))).isNull();
        assertThat(BlobHash.tryParse("../" + hex.substring(3))).isNull();
        assertThat(BlobHash.tryParse(hex + "0")).isNull();
        assertThat(BlobHash.tryParse(null)).isNull();
        assertThatThrownBy(() -> new BlobHash("g".repeat(64))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BlobHash.of(new byte[31])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BlobHash(null)).isInstanceOf(NullPointerException.class);
    }
}
