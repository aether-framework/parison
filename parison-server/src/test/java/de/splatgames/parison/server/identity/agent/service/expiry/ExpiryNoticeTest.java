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

package de.splatgames.parison.server.identity.agent.service.expiry;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.platform.mail.service.MailMessage;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the expiry notice in its three languages and how a language is chosen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpiryNoticeTest {

    /**
     * When the agent stops working in the tests.
     */
    private static final Instant ENDS = Instant.parse("2027-03-04T10:00:00Z");

    @Test
    @DisplayName("German addresses the person with du and writes the day as German does")
    void german() {
        final MailMessage mail = ExpiryNotice.message("de-AT", "aiko@example.com", "Aiko", "Claude", ENDS,
                "https://parison.example/account/agents");

        assertThat(mail.to()).isEqualTo("aiko@example.com");
        assertThat(mail.subject()).isEqualTo("Dein Agent „Claude“ hört am 4. März 2027 auf");
        assertThat(mail.text()).startsWith("Hallo Aiko,").contains("dein Agent", "Du kannst ihn")
                .contains("4. März 2027 (UTC)").contains("https://parison.example/account/agents")
                .doesNotContain(" Sie ", " Ihr");
    }

    @Test
    @DisplayName("Japanese and English carry the day in their own form, and without a link there is none")
    void japaneseAndEnglish() {
        final MailMessage japanese = ExpiryNotice.message("ja", "a@example.com", "愛子", "Claude", ENDS, null);
        final MailMessage english = ExpiryNotice.message(null, "a@example.com", "Aiko", "Claude", ENDS, null);

        assertThat(japanese.subject()).contains("「Claude」", "2027年3月4日");
        assertThat(japanese.text()).startsWith("愛子 さん").doesNotContain("http");
        assertThat(english.subject()).isEqualTo("Your agent \"Claude\" stops working on March 4, 2027");
        assertThat(english.text()).startsWith("Hello Aiko,").doesNotContain("Your agents:");
    }

    @Test
    @DisplayName("a language outside en, de and ja means English")
    void languages() {
        assertThat(ExpiryNotice.language("de-DE")).isEqualTo("de");
        assertThat(ExpiryNotice.language("ja")).isEqualTo("ja");
        assertThat(ExpiryNotice.language("fr")).isNull();
        assertThat(ExpiryNotice.language(" ")).isNull();
        assertThat(ExpiryNotice.language(null)).isNull();
        assertThat(ExpiryNotice.message("fr", "a@example.com", "Aiko", "Claude", ENDS, null).subject())
                .startsWith("Your agent");
    }
}
