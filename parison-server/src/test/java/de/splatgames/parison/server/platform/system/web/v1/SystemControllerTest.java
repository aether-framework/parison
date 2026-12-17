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

package de.splatgames.parison.server.platform.system.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.content.history.service.HistoryProperties;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.system.dto.SystemInfo;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.info.BuildProperties;

/**
 * Checks how the system endpoint reports the bounds of the content history, without a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SystemControllerTest {

    @Test
    @DisplayName("the retention is reported in whole days with the maximum per path as configured")
    void reportsTheConfiguredBounds() {
        assertThat(this.historyOf(Duration.ofDays(30), 50)).isEqualTo(new SystemInfo.History(30, 50));
        assertThat(this.historyOf(Duration.ofDays(365), 200)).isEqualTo(new SystemInfo.History(365, 200));
    }

    @Test
    @DisplayName("a retention that is not a whole number of days is rounded down, and under a day is 0")
    void roundsPartialDaysDown() {
        assertThat(this.historyOf(Duration.ofHours(36), 7).retentionDays()).isEqualTo(1);
        assertThat(this.historyOf(Duration.ofHours(12), 7).retentionDays()).isZero();
    }

    @Test
    @DisplayName("the history bounds refuse a negative retention and a maximum below 1")
    void historyBoundsAreValidated() {
        assertThatThrownBy(() -> new SystemInfo.History(-1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SystemInfo.History(1, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Creates a controller with the given history properties and no build information or modules, and returns the
     * history bounds it reports.
     *
     * @param retention  the configured retention
     * @param maxPerPath the configured maximum per path
     * @return the reported bounds
     */
    @NotNull
    private SystemInfo.History historyOf(@NotNull final Duration retention, final int maxPerPath) {
        final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        final SystemController controller = new SystemController(beans.getBeanProvider(BuildProperties.class),
                beans.getBeanProvider(ModuleRegistry.class), new HistoryProperties(retention, maxPerPath));
        return controller.system().history();
    }
}
