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

package de.splatgames.parison.server.content.history.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import java.time.Duration;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * Checks how {@link HistoryProperties} binds and validates the {@code parison.history.*} properties, and how
 * {@link ContentChangeKind} reads the labels of save requests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HistoryPropertiesTest {

    @Test
    @DisplayName("keeps 365 days and 200 rows per path when nothing is configured")
    void hasDefaults() {
        final HistoryProperties properties = bind(Map.of("parison.other", "x"));

        assertThat(properties.retention()).isEqualTo(Duration.ofDays(365));
        assertThat(properties.maxPerPath()).isEqualTo(200);
    }

    @Test
    @DisplayName("binds a configured retention and maximum")
    void bindsConfiguredValues() {
        final HistoryProperties properties = bind(Map.of("parison.history.retention", "30d",
                "parison.history.max-per-path", "1"));

        assertThat(properties.retention()).isEqualTo(Duration.ofDays(30));
        assertThat(properties.maxPerPath()).isEqualTo(1);
    }

    @Test
    @DisplayName("refuses a retention that is not positive and a maximum below one")
    void refusesInvalidValues() {
        assertThatThrownBy(() -> bind(Map.of("parison.history.retention", "0s"))).isInstanceOf(BindException.class)
                .rootCause().hasMessage("parison.history.retention must be positive; it is PT0S");
        assertThatThrownBy(() -> bind(Map.of("parison.history.max-per-path", "0")))
                .isInstanceOf(BindException.class).rootCause()
                .hasMessage("parison.history.max-per-path must be at least 1; it is 0");
        assertThatThrownBy(() -> new HistoryProperties(null, 1)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("reads change kinds case-insensitively, edit by default, and refuses other labels")
    void readsChangeKinds() {
        assertThat(ContentChangeKind.fromLabel(null)).isEqualTo(ContentChangeKind.EDIT);
        assertThat(ContentChangeKind.fromLabel(" ")).isEqualTo(ContentChangeKind.EDIT);
        assertThat(ContentChangeKind.fromLabel(" Restore ")).isEqualTo(ContentChangeKind.RESTORE);
        assertThat(ContentChangeKind.fromLabel("import")).isEqualTo(ContentChangeKind.IMPORT);
        assertThatThrownBy(() -> ContentChangeKind.fromLabel("migration")).isInstanceOf(ApiException.class);
        assertThat(ContentChangeKind.ofStored("restore")).isEqualTo(ContentChangeKind.RESTORE);
        assertThatThrownBy(() -> ContentChangeKind.ofStored("RESTORE")).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Binds the properties from a map.
     *
     * @param values the property values
     * @return the bound properties
     */
    @NotNull
    private static HistoryProperties bind(@NotNull final Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("parison.history",
                HistoryProperties.class);
    }
}
