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

package de.splatgames.parison.module.api;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that {@link ModuleApi} reports the version of this build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleApiTest {

    @Test
    @DisplayName("reports the version the build filled in")
    void reportsBuildVersion() {
        assertThat(ModuleApi.version()).hasToString(System.getProperty("parison.expected.version"));
    }

    @Test
    @DisplayName("drops only the snapshot marker for compatibility checks")
    void dropsFinalSnapshot() {
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("0.1.0-SNAPSHOT"))).hasToString("0.1.0");
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("1.0.0-rc.1-SNAPSHOT"))).hasToString("1.0.0-rc.1");
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("1.0.0-rc.1"))).hasToString("1.0.0-rc.1");
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("1.0.0"))).hasToString("1.0.0");
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("1.0.0-rc.SNAPSHOT"))).hasToString("1.0.0-rc");
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("1.0.0--SNAPSHOT"))).hasToString("1.0.0--SNAPSHOT");
        assertThat(ModuleApi.withoutSnapshot(SemanticVersion.parse("1.0.0-SNAPSHOT.1")))
                .hasToString("1.0.0-SNAPSHOT.1");
        assertThat(VersionRange.parse("^0.1").matches(ModuleApi.compatibilityVersion())).isTrue();
    }
}
