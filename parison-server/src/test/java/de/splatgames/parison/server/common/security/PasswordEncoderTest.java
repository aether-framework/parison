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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

/**
 * Checks the server's own password encoder, which the Spring tests replace by a cheaper one with the same formats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PasswordEncoderTest {

    /**
     * A password.
     */
    private static final String PASSWORD = "correct horse battery";

    @Test
    @DisplayName("new passwords are PBKDF2 hashes with Spring Security's 2022 parameters, under the format's name")
    void hashesWithTheCurrentParameters() {
        final PasswordEncoder encoder = new SecurityConfiguration().passwordEncoder();
        final String prefix = "{" + SecurityConfiguration.PASSWORD_FORMAT + "}";

        final String hash = encoder.encode(PASSWORD);

        assertThat(hash).startsWith(prefix);
        assertThat(Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()
                .matches(PASSWORD, hash.substring(prefix.length()))).isTrue();
        assertThat(encoder.matches(PASSWORD, hash)).isTrue();
        assertThat(encoder.matches("wrong horse battery", hash)).isFalse();
    }

    @Test
    @DisplayName("a stored bcrypt hash still verifies and asks for an upgrade")
    void verifiesBcrypt() {
        final PasswordEncoder encoder = new SecurityConfiguration().passwordEncoder();
        final String hash = "{bcrypt}" + new BCryptPasswordEncoder().encode(PASSWORD);

        assertThat(encoder.matches(PASSWORD, hash)).isTrue();
        assertThat(encoder.upgradeEncoding(hash)).isTrue();
    }
}
