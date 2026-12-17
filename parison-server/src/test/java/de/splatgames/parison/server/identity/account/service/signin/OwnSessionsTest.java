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

package de.splatgames.parison.server.identity.account.service.signin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how sessions are named: the browser and system of a user agent, and the handle of a session id.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnSessionsTest {

    @Test
    @DisplayName("the browser and system are read from the user agent, the most specific token first")
    void namesDevices() {
        assertThat(OwnSessions.device("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like "
                + "Gecko) Chrome/138.0.0.0 Safari/537.36 Edg/138.0.0.0")).isEqualTo("Edge|Windows");
        assertThat(OwnSessions.device("Mozilla/5.0 (Macintosh; Intel Mac OS X 15_5) AppleWebKit/605.1.15 (KHTML, "
                + "like Gecko) Version/18.5 Safari/605.1.15")).isEqualTo("Safari|macOS");
        assertThat(OwnSessions.device("Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0"))
                .isEqualTo("Firefox|Linux");
        assertThat(OwnSessions.device("Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/138.0.0.0 Mobile Safari/537.36")).isEqualTo("Chrome|Android");
        assertThat(OwnSessions.device("curl/8.15.0")).isEqualTo("|");
        assertThat(OwnSessions.device(null)).isEqualTo("|");
    }

    @Test
    @DisplayName("a session's handle is 16 hexadecimal digits of the SHA-256 of its id, never the id")
    void handlesSessions() {
        assertThat(OwnSessions.handle("abc")).isEqualTo("ba7816bf8f01cfea");
        assertThat(OwnSessions.handle("abc")).doesNotContain("abc");
    }
}
