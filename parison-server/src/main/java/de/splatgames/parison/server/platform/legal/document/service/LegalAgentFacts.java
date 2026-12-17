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
package de.splatgames.parison.server.platform.legal.document.service;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.platform.legal.document.dto.LegalDocumentViews;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;

/**
 * The facts about how agents process data on this server, read from its settings, so an operator's privacy policy
 * can state them and a reader can check them.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LegalAgentFacts {

    /**
     * The server settings.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the service.
     *
     * @param settings the server settings
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public LegalAgentFacts(@NotNull final ServerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the facts as the settings stand now.
     *
     * @return the facts
     */
    @NotNull
    public LegalDocumentViews.AgentFacts facts() {
        final AgentSettings agents = this.settings.agents();
        return new LegalDocumentViews.AgentFacts(agents.agentsEnabled(), agents.connectionKeysAllowed(),
                agents.dynamicRegistration(), Arrays.stream(AgentMode.values()).map(Enum::name).toList(),
                agents.keyLifetime().toString(), agents.unusedExpiry().toString(), agents.callsPerMinute(),
                agents.writesPerHour(), agents.resultCharacters(), true);
    }
}
