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

package de.splatgames.parison.server.common.config;

import java.time.Clock;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the clock every timestamp of the server comes from, so tests can fix the time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfiguration {

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public TimeConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the system clock in UTC, ticking in whole microseconds and never going back.
     *
     * <p>Databases store timestamps with microsecond precision. A finer clock would make a response right after a
     * change show a different time than every later read of the same resource. Time synchronization may step the
     * system clock back; the {@link ForwardClock} keeps the times the server takes in the order it takes them.
     *
     * @return the clock
     */
    @NotNull
    @Bean
    public Clock clock() {
        return new ForwardClock(Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000)));
    }
}
