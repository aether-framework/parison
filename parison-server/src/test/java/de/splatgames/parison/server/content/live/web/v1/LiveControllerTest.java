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

package de.splatgames.parison.server.content.live.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the handshake's rules for the origin, the subprotocol and the CSRF token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveControllerTest {

    @Test
    @DisplayName("the origin must be the request's own scheme and host, or the public address")
    void checksTheOrigin() {
        assertThat(LiveController.sameOrigin("http://localhost:8080", false, "localhost:8080", Optional.empty()))
                .isTrue();
        assertThat(LiveController.sameOrigin("HTTP://LocalHost:8080", false, "localhost:8080", Optional.empty()))
                .isTrue();
        assertThat(LiveController.sameOrigin("http://localhost:8080", true, "localhost:8080", Optional.empty()))
                .as("the scheme counts").isFalse();
        assertThat(LiveController.sameOrigin("https://parison.example", false, "10.0.0.5:8080",
                Optional.of(URI.create("https://parison.example/")))).as("behind a proxy").isTrue();
        assertThat(LiveController.sameOrigin("https://parison.example:443", true, "parison.example",
                Optional.empty())).as("the default port").isTrue();
        assertThat(LiveController.sameOrigin("http://evil.example", false, "localhost:8080", Optional.empty()))
                .isFalse();
        assertThat(LiveController.sameOrigin("null", false, "localhost:8080", Optional.empty())).isFalse();
        assertThat(LiveController.sameOrigin(null, false, "localhost:8080", Optional.empty())).isFalse();
        assertThat(LiveController.sameOrigin("http://localhost:8080", false, null, Optional.empty())).isFalse();
        assertThat(LiveController.sameOrigin("file:///etc", false, "localhost", Optional.empty())).isFalse();
    }

    @Test
    @DisplayName("the subprotocol may stand among others in one or several headers")
    void findsTheSubprotocol() {
        assertThat(LiveController.asksFor(List.of("parison.live.1"))).isTrue();
        assertThat(LiveController.asksFor(List.of("chat, parison.live.1"))).isTrue();
        assertThat(LiveController.asksFor(List.of("chat", "parison.live.1"))).isTrue();
        assertThat(LiveController.asksFor(List.of("parison.live.2"))).isFalse();
        assertThat(LiveController.asksFor(List.of())).isFalse();
    }

    @Test
    @DisplayName("the CSRF token must be present, not empty and equal to the cookie")
    void comparesTheToken() {
        assertThat(LiveController.matches("abc", "abc")).isTrue();
        assertThat(LiveController.matches("abd", "abc")).isFalse();
        assertThat(LiveController.matches("", "")).isFalse();
        assertThat(LiveController.matches(null, "abc")).isFalse();
        assertThat(LiveController.matches("abc", null)).isFalse();
    }
}
