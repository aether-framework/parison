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

package de.splatgames.parison.server.content.live.service;

import de.splatgames.parison.server.content.live.service.access.LiveAccessService;
import java.time.Clock;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Makes the live channel's hub and scheduler.
 *
 * <p>The hub runs with {@link LiveLimits#defaults()} and every {@link LiveOpHandler} bean. The sweep and the
 * recheck of access come from {@code parison.live.sweep-interval} (5 s) and {@code parison.live.access-recheck} (15 s),
 * so the server's tests can see a revoked access without waiting out the real period. Spring closes the hub
 * before the scheduler when the server stops, so every open connection receives the close code
 * {@link LiveProtocol#GOING_AWAY} while the threads still run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class LiveConfiguration {

    /**
     * Creates the configuration.
     */
    public LiveConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the scheduler on the system clock; Spring closes it when the server stops.
     *
     * @return the scheduler
     */
    @NotNull
    @Bean
    public SystemLiveScheduler liveScheduler() {
        return new SystemLiveScheduler(Clock.systemUTC());
    }

    /**
     * Returns the hub; Spring closes it when the server stops.
     *
     * @param access    answers who may do what
     * @param handlers  the operation handlers
     * @param scheduler the scheduler
     * @param sweep     how often the hub looks for silent connections and due access checks
     * @param recheck   how often the access of every subscription and watch is checked again
     * @return the hub
     */
    @NotNull
    @Bean
    public LiveHub liveHub(@NotNull final LiveAccessService access,
                           @NotNull final ObjectProvider<LiveOpHandler> handlers,
                           @NotNull final SystemLiveScheduler scheduler,
                           @NotNull @Value("${parison.live.sweep-interval:5s}") final Duration sweep,
                           @NotNull @Value("${parison.live.access-recheck:15s}") final Duration recheck) {
        return new LiveHub(access, handlers.orderedStream().toList(), scheduler,
                LiveLimits.defaults().withAccessChecks(sweep, recheck));
    }
}
