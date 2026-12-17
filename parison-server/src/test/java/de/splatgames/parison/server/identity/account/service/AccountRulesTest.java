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

package de.splatgames.parison.server.identity.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the password rules (length in code points, the common-password list and the username) and the email
 * addresses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AccountRulesTest {

    @Test
    @DisplayName("a password has 12 to 256 characters, counted as code points")
    void countsCodePoints() {
        assertThat(AccountRules.requirePassword("abcdefghijk#", "mia")).isEqualTo("abcdefghijk#");
        assertThatThrownBy(() -> AccountRules.requirePassword("abcdefghij#", "mia")).isInstanceOf(ApiException.class)
                .hasMessage("The password needs at least 12 characters");

        final String longest = "あ".repeat(256);
        assertThat(longest.getBytes(StandardCharsets.UTF_8)).hasSize(768);
        assertThat(AccountRules.requirePassword(longest, "mia")).isEqualTo(longest);
        assertThatThrownBy(() -> AccountRules.requirePassword(longest + "あ", "mia"))
                .isInstanceOf(ApiException.class).hasMessage("The password has more than 256 characters");

        final String emoji = "😀".repeat(12);
        assertThat(emoji).hasSize(24);
        assertThat(AccountRules.requirePassword(emoji, "mia")).isEqualTo(emoji);
        assertThatThrownBy(() -> AccountRules.requirePassword("😀".repeat(11), "mia"))
                .isInstanceOf(ApiException.class).hasMessage("The password needs at least 12 characters");
    }

    @Test
    @DisplayName("a common password is refused whatever its case")
    void refusesCommonPasswords() {
        assertThat(AccountRules.isCommonPassword("qwerty123456")).isTrue();
        assertThat(AccountRules.isCommonPassword("QWERTY123456")).isTrue();
        assertThat(AccountRules.isCommonPassword("correct horse battery")).isFalse();
        assertThatThrownBy(() -> AccountRules.requirePassword("PasswordPassword", "mia"))
                .isInstanceOf(ApiException.class).hasMessage("This password is one of the most common passwords, so "
                        + "it is guessed first; choose another one");
    }

    @Test
    @DisplayName("the password may not be the username")
    void refusesTheUsername() {
        assertThatThrownBy(() -> AccountRules.requirePassword("Translator.Mia", "translator.mia"))
                .isInstanceOf(ApiException.class).hasMessage("The password is the username; choose another one");
    }

    @Test
    @DisplayName("a missing password is refused, and a null username is a programming error")
    void rejectsMissingValues() {
        assertThatThrownBy(() -> AccountRules.requirePassword(null, "mia")).isInstanceOf(ApiException.class)
                .hasMessage("The password is missing");
        assertThatThrownBy(() -> AccountRules.requirePassword("abcdefghijk#", null))
                .isInstanceOf(NullPointerException.class).hasMessage("username");
    }

    @Test
    @DisplayName("an email address is stored stripped and in lower case, blank means none, and a malformed one fails")
    void checksEmailAddresses() {
        assertThat(AccountRules.email("  Aiko.Tanaka+work@Studio.Example.COM "))
                .isEqualTo("aiko.tanaka+work@studio.example.com");
        assertThat(AccountRules.email(null)).isNull();
        assertThat(AccountRules.email("   ")).isNull();
        assertThatThrownBy(() -> AccountRules.email("aiko@localhost")).isInstanceOf(ApiException.class)
                .hasMessage("\"aiko@localhost\" is no email address; it looks like name@example.com");
        assertThatThrownBy(() -> AccountRules.email("two@@example.com")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> AccountRules.email("Aiko <aiko@example.com>")).isInstanceOf(ApiException.class);
        final String longest = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(61);
        assertThat(longest).hasSize(254);
        assertThat(AccountRules.email(longest)).isEqualTo(longest);
        assertThatThrownBy(() -> AccountRules.email(longest + "d")).isInstanceOf(ApiException.class);
    }
}
