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

package de.splatgames.parison.examples.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnArea;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the example map module's comment anchor: its declaration and its stored form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommentAnchorExamplesTest {

    @Test
    @DisplayName("the example maps take comments pinned to an area, stored as the module's own payload")
    void declaresTheAnchor() {
        final ModuleDefinition maps = ModuleDefinition.of(new MapsModule());

        assertThat(maps.document(MapsModule.MAP).orElseThrow().comments()).containsSame(SpawnArea.ANCHOR);
        assertThat(maps.payloads()).anySatisfy(payload -> assertThat(payload.type()).isEqualTo(SpawnArea.TYPE));
        final ContributedPayload stored = SpawnArea.ANCHOR.payload(SpawnArea.CURRENT, new SpawnArea(2, 180, 9, 24));
        assertThat(stored.data().toString()).isEqualTo("{\"x\":2,\"y\":180,\"width\":9,\"height\":24}");
        assertThat(SpawnArea.ANCHOR.read(stored).result()).contains(new SpawnArea(2, 180, 9, 24));
        assertThatThrownBy(() -> new SpawnArea(0, 0, 0, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
