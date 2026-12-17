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

package de.splatgames.parison.server.identity.provider.service.signin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests that a return path can only ever lead to a page of this server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReturnPathTest {

    @ParameterizedTest
    @ValueSource(strings = {"/", "/account", "/account/security", "/server/people?filter=invited",
        "/projects/starfall/texts?lang=de&q=a%20b", "/p/%C3%A4"})
    @DisplayName("a page of this server, with or without a query, is accepted as it is")
    void pagesAreAccepted(@NotNull final String path) {
        assertThat(ReturnPath.safe(path)).isTrue();
        assertThat(ReturnPath.checked(path)).isEqualTo(path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"//evil.example", "///evil.example", "/\\evil.example", "\\\\evil.example",
        "https://evil.example/", "HTTPS://evil.example", "javascript:alert(1)", "data:text/html,x", "evil.example",
        "account", "/%2F%2Fevil.example", "/%2f/evil.example", "/%5Cevil.example", "/%5c%5cevil", "/%252F%252Fevil",
        "/a%00b", "/a%0d%0aSet-Cookie:x=1", "/a%7f", "/a\rb", "/a\nb", "/a\tb", "/a b", "/a#b", "/ä",
        "/api", "/api/v1/session", "/api/v1/sign-in/providers/keycloak", "/a\\b", "/%zz"})
    @DisplayName("a path that could lead to another host, into the API or be decoded into one is refused")
    void escapesAreRefused(@NotNull final String path) {
        assertThat(ReturnPath.safe(path)).as(path).isFalse();
        assertThatThrownBy(() -> ReturnPath.checked(path)).isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("a path longer than the limit is refused")
    void longPathsAreRefused() {
        assertThat(ReturnPath.safe("/" + "a".repeat(ReturnPath.MAX_LENGTH))).isFalse();
        assertThat(ReturnPath.safe("/" + "a".repeat(ReturnPath.MAX_LENGTH - 1))).isTrue();
    }

    @Test
    @DisplayName("no path means the default page, and a parameter is added with ? or &")
    void defaultsAndParameters() {
        assertThat(ReturnPath.checked(null)).isNull();
        assertThat(ReturnPath.checked("")).isNull();
        assertThat(ReturnPath.with("/account", "confirmed=x")).isEqualTo("/account?confirmed=x");
        assertThat(ReturnPath.with("/people?filter=all", "confirmed=x")).isEqualTo("/people?filter=all&confirmed=x");
    }
}
