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

package de.splatgames.parison.server.content.live.agent;

import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.live.service.LiveHub;
import de.splatgames.parison.server.content.live.service.SystemLiveScheduler;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the agents' in-process participation in the live channel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class AgentLiveConfiguration {

    /**
     * Creates the configuration.
     */
    public AgentLiveConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the agents' participation, which serves as both {@link AgentLive} and {@link AgentPresence}; Spring
     * takes every agent out of the live channel when the server stops.
     *
     * @param hub       the live channel
     * @param scheduler its clock and timer
     * @param documents finds the project of a document
     * @return the participation
     */
    @NotNull
    @Bean
    public AgentParticipants agentParticipants(@NotNull final LiveHub hub,
                                               @NotNull final SystemLiveScheduler scheduler,
                                               @NotNull final DocumentRepository documents) {
        return new AgentParticipants(hub, scheduler, documentId -> documents.findById(documentId)
                .map(DocumentEntity::projectId).orElse(null));
    }
}
