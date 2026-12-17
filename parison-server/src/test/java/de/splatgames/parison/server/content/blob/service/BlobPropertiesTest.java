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

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Keeps the grace period long enough that content an upload stored but has not yet put to use is never collected.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BlobPropertiesTest {

    @Test
    @DisplayName("the grace period is at least an hour")
    void requiresAnHourOfGrace() {
        assertThat(new BlobProperties(Duration.ofHours(1)).grace()).isEqualTo(Duration.ofHours(1));
        assertThatThrownBy(() -> new BlobProperties(Duration.ofMinutes(59)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("parison.blobs.grace must be at least PT1H; it is PT59M");
        assertThatThrownBy(() -> new BlobProperties(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }
}
