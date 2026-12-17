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

package de.splatgames.parison.server.content.document.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link PartRow}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class PartRowTest {

    @Test
    @DisplayName("a part with content carries the SHA-256 and the UTF-8 length of its text")
    void hashesContent() {
        final PartRow row = PartRow.of("cells/a", 2, "{\"values\":[1]}", 7);

        assertThat(row.hash()).isEqualTo("5534e7b7fc4cf38282e2726b2061af4d143b26d7f39b97bd857e56dd10f5abb9");
        assertThat(row.bytes()).isEqualTo(14);
        assertThat(row.revision()).isEqualTo(7);
        assertThat(row.dataVersion()).isEqualTo(2);
        assertThat(PartRow.of("cells/a", 1, "\"ä\"", 1).bytes()).isEqualTo(4);
    }

    @Test
    @DisplayName("a removal has no content, no hash and no length")
    void removes() {
        final PartRow removal = PartRow.removal("cells/a", 9);

        assertThat(removal.content()).isNull();
        assertThat(removal.hash()).isNull();
        assertThat(removal.bytes()).isZero();
        assertThat(removal.revision()).isEqualTo(9);
        assertThatThrownBy(() -> PartRow.removal(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PartRow.of("cells/a", 1, null, 1)).isInstanceOf(NullPointerException.class);
    }
}
