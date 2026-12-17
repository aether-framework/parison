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

package de.splatgames.parison.server.platform.modules.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.dto.ModuleName;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.modules.persistence.ModuleNameEntity;
import de.splatgames.parison.server.platform.modules.persistence.ModuleNameRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Checks that the server remembers the names of the modules it loaded, and keeps those of modules that are gone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class)
@ActiveProfiles("test")
final class ModuleNamesTest {

    /**
     * The id of a module whose jar is no longer installed.
     */
    private static final String GONE = "acme.gone";

    /**
     * The component under test.
     */
    @Autowired
    private ModuleNames names;

    /**
     * The stored names.
     */
    @Autowired
    private ModuleNameRepository repository;

    /**
     * The installed modules.
     */
    @Autowired
    private ModuleRegistry registry;

    /**
     * Removes the row of the gone module, so other tests see only what the server loaded.
     */
    @AfterEach
    void forgetGone() {
        this.repository.deleteById(GONE);
    }

    @Test
    @DisplayName("the installed modules are named once the server is ready")
    void remembersInstalled() {
        assertThat(this.names.names()).contains(new ModuleName("core.translation", "Translation",
                Map.of("de", "Übersetzung", "ja", "翻訳")));
    }

    @Test
    @DisplayName("a module that is no longer installed keeps its name and translations, sorted among the others")
    void keepsGoneModules() {
        this.repository.save(new ModuleNameEntity(GONE, "Characters", "{\"de\":\"Figuren\",\"ja\":\"キャラクター\"}",
                Instant.parse("2026-01-01T00:00:00Z")));

        this.names.remember(this.registry.modules());

        assertThat(this.names.names()).extracting(ModuleName::id).containsSubsequence(GONE, "core.translation");
        assertThat(this.names.names()).contains(new ModuleName(GONE, "Characters",
                Map.of("de", "Figuren", "ja", "キャラクター")));
    }

    @Test
    @DisplayName("loading a module again replaces the name stored for its id")
    void replacesStaleNames() {
        final ModuleNameEntity stale = this.repository.findById("core.translation").orElseThrow();
        stale.seen("Old name", "{}", Instant.parse("2026-01-01T00:00:00Z"));
        this.repository.save(stale);

        this.names.remember(this.registry.modules());

        assertThat(this.names.names()).contains(new ModuleName("core.translation", "Translation",
                Map.of("de", "Übersetzung", "ja", "翻訳")));
    }
}
