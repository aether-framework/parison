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

package de.splatgames.parison.module.api.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tells the files a format sees apart by what they are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AssetInfoTest {

    @Test
    @DisplayName("a sound has a length and no dimensions, an image the other way round, any other file neither")
    void tellsFilesApart() {
        final AssetInfo waltz = AssetInfo.sound("waltz.ogg", "audio/ogg", 90_000, 61_500);
        assertThat(waltz.isSound()).isTrue();
        assertThat(waltz.isImage()).isFalse();
        assertThat(waltz.durationMs()).isEqualTo(61_500);
        assertThat(AssetInfo.image("hero.png", "image/png", 10, 4, 4).isSound()).isFalse();
        assertThat(AssetInfo.file("notes.txt", "application/octet-stream", 10).isSound()).isFalse();
    }

    @Test
    @DisplayName("a sound without a length is refused")
    void refusesNoLength() {
        assertThatThrownBy(() -> AssetInfo.sound("waltz.ogg", "audio/ogg", 1, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("1 millisecond");
    }
}
