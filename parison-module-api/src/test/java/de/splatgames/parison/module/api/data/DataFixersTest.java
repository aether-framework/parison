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
package de.splatgames.parison.module.api.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.core.schema.SimpleSchemaRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the ready-made bootstraps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataFixersTest {

    @Test
    @DisplayName("data without an older version gets the schema of its version, whatever it is")
    void none() {
        for (final int version : new int[] {1, 7}) {
            final SimpleSchemaRegistry schemas = new SimpleSchemaRegistry();
            DataFixers.none(new DataVersion(version)).registerSchemas(schemas);
            assertThat(schemas.require(new DataVersion(version)).version()).isEqualTo(new DataVersion(version));
        }
        assertThatNullPointerException().isThrownBy(() -> DataFixers.none(null));
    }
}
