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

package de.splatgames.parison.server.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

/**
 * Checks that a browser session ends after its absolute lifetime, however busy it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SessionLifetimeTest {

    @Test
    @DisplayName("a session older than the lifetime is invalidated; a younger one stays")
    void endsOldSessions() throws Exception {
        final SettableClock clock = new SettableClock();
        final SessionLifetime filter = new SessionLifetime(Duration.ofDays(30), clock);
        final MockHttpSession session = new MockHttpSession();
        clock.advance(Duration.ofDays(29));
        filter.doFilter(with(session), new MockHttpServletResponse(), new MockFilterChain());
        assertThat(session.isInvalid()).isFalse();

        clock.advance(Duration.ofDays(2));
        filter.doFilter(with(session), new MockHttpServletResponse(), new MockFilterChain());
        assertThat(session.isInvalid()).isTrue();
    }

    /**
     * Builds a request of a session.
     *
     * @param session the session
     * @return the request
     */
    @NotNull
    private static MockHttpServletRequest with(@NotNull final MockHttpSession session) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        return request;
    }
}
