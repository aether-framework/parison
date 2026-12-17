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

package de.splatgames.parison.server.platform.system.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.info.BuildProperties;

/**
 * Tests how {@link SystemVersion} derives the reported version.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SystemVersionTest {

    @Test
    @DisplayName("reports the version from the build information")
    void reportsBuildVersion() {
        final Properties properties = new Properties();
        properties.setProperty("version", "1.2.3");

        assertThat(SystemVersion.of(new BuildProperties(properties))).isEqualTo("1.2.3");
    }

    @Test
    @DisplayName("reports unknown without build information")
    void reportsUnknownWithoutBuildInformation() {
        assertThat(SystemVersion.of(null)).isEqualTo("unknown");
    }

    @Test
    @DisplayName("reports unknown when the build information has no or a blank version")
    void reportsUnknownWithoutVersion() {
        final Properties blank = new Properties();
        blank.setProperty("version", "  ");

        assertThat(SystemVersion.of(new BuildProperties(new Properties()))).isEqualTo("unknown");
        assertThat(SystemVersion.of(new BuildProperties(blank))).isEqualTo("unknown");
    }
}
