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

package de.splatgames.parison.server.platform.settings.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks the server settings over real HTTP: defaults, checked changes, the sealed email password, and the security
 * log entries of every change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:server-settings;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ServerSettingsApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the stored rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Opens the stored email password, as the code that sends email does.
     */
    @Autowired
    private ServerSettings settings;

    @Test
    @DisplayName("administrators read and change the settings; one invalid value changes nothing")
    void changesSettings() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient mia = admin.createUser(this.port, "mia");
        assertThat(mia.send("GET", "/api/v1/server/settings", null).status()).isEqualTo(403);
        assertThat(mia.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("localLogin",
                "EVERYONE"))).status()).isEqualTo(403);

        assertThat(admin.send("GET", "/api/v1/server/settings", null).body()).isEqualTo("{\"publicUrl\":null,"
                + "\"email\":null,\"localLogin\":\"EVERYONE\",\"secondFactor\":{\"requiredFor\":\"NOBODY\","
                + "\"gracePeriodHours\":48},\"files\":{\"maxFileBytes\":67108864,\"maxImagePixels\":67108864,"
                + "\"maxImageSide\":16384,\"maxImageFrames\":1000}}");

        final HttpTestClient.Answer invalid = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(
                Map.of("localLogin", "NOT_FOR_PROVIDER_ACCOUNTS", "secondFactor", Map.of("gracePeriodHours", 721))));
        assertThat(invalid.status()).isEqualTo(422);
        assertThat(invalid.detail()).isEqualTo("The grace period must be 0 to 720 hours");
        assertThat(admin.send("GET", "/api/v1/server/settings", null).tree().get("localLogin").stringValue())
                .isEqualTo("EVERYONE");

        final Map<String, Object> email = new HashMap<>();
        email.put("host", "smtp.example.com");
        email.put("username", "parison");
        email.put("password", "smtp secret 42");
        email.put("from", "parison@example.com");
        final JsonNode changed = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of(
                "publicUrl", "http://Parison.Example.com:8080/", "email", email, "localLogin",
                "NOT_FOR_PROVIDER_ACCOUNTS", "secondFactor", Map.of("requiredFor", "ADMINISTRATORS",
                        "gracePeriodHours", 24)))).tree();
        assertThat(changed.toString()).isEqualTo("{\"publicUrl\":\"http://parison.example.com:8080\",\"email\":"
                + "{\"host\":\"smtp.example.com\",\"port\":587,\"security\":\"STARTTLS\",\"username\":\"parison\","
                + "\"from\":\"parison@example.com\",\"passwordSet\":true},\"localLogin\":\"NOT_FOR_PROVIDER_ACCOUNTS\","
                + "\"secondFactor\":{\"requiredFor\":\"ADMINISTRATORS\",\"gracePeriodHours\":24},\"files\":"
                + "{\"maxFileBytes\":67108864,\"maxImagePixels\":67108864,\"maxImageSide\":16384,"
                + "\"maxImageFrames\":1000}}");

        final String stored = this.jdbc.sql("SELECT setting_value FROM server_setting WHERE name = 'smtp.password'")
                .query(String.class).single();
        assertThat(stored).startsWith("v1.").doesNotContain("smtp secret");
        assertThat(this.settings.emailPassword()).hasValue("smtp secret 42");

        final Map<String, Object> keep = new HashMap<>(email);
        keep.remove("password");
        keep.put("from", "studio@example.com");
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("email", keep))).tree()
                .get("email").get("passwordSet").booleanValue()).as("the same server keeps its password").isTrue();
        assertThat(this.settings.emailPassword()).hasValue("smtp secret 42");

        final Map<String, Object> elsewhere = new HashMap<>(keep);
        elsewhere.put("host", "attacker.example.net");
        elsewhere.put("security", "NONE");
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("email", elsewhere)))
                .tree().get("email").get("passwordSet").booleanValue()).isFalse();
        assertThat(this.settings.emailPassword()).as("the password never goes to another server").isEmpty();

        final Map<String, Object> tls = new HashMap<>(email);
        tls.put("security", "TLS");
        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("email", tls))).tree()
                .get("email").toString()).isEqualTo("{\"host\":\"smtp.example.com\",\"port\":465,\"security\":"
                + "\"TLS\",\"username\":\"parison\",\"from\":\"parison@example.com\",\"passwordSet\":true}");
        assertThat(this.settings.emailPassword()).as("a new password in the same change stays")
                .hasValue("smtp secret 42");

        assertThat(admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("email",
                Map.of("host", "smtp.example.com", "from", "not an address")))).detail())
                .isEqualTo("The sender address \"not an address\" is no email address");
        final JsonNode removed = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("email",
                Map.of("host", ""), "publicUrl", ""))).tree();
        assertThat(removed.get("email").isNull()).isTrue();
        assertThat(removed.get("publicUrl").isNull()).isTrue();
        assertThat(this.settings.emailPassword()).isEmpty();

        final String log = admin.send("GET", "/api/v1/security-events?kind=SETTINGS_CHANGED&limit=200", null)
                .body();
        assertThat(log).doesNotContain("smtp secret").contains("\"setting\":\"smtp.password\",\"value\":\"changed\"")
                .contains("\"setting\":\"local-login\",\"value\":\"NOT_FOR_PROVIDER_ACCOUNTS\"")
                .contains("\"setting\":\"smtp\",\"value\":\"removed\"")
                .contains("\"setting\":\"public-url\",\"value\":\"removed\"");
    }

    @Test
    @DisplayName("administrators change the limits of files and images within their ranges, and the server holds "
            + "every file to them")
    void changesFileLimits() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();

        final HttpTestClient.Answer tooSmall = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(
                Map.of("files", Map.of("maxImageSide", 4096, "maxFileBytes", 1_048_575))));
        final HttpTestClient.Answer tooLarge = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(
                Map.of("files", Map.of("maxImageFrames", 100_001))));
        final JsonNode changed = admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("files",
                Map.of("maxFileBytes", 1_073_741_824L, "maxImageSide", 256)))).tree();

        assertThat(tooSmall.status()).isEqualTo(422);
        assertThat(tooSmall.detail()).isEqualTo("The limit of the file size must be 1048576 to 1073741824; it is "
                + "1048575");
        assertThat(tooLarge.status()).isEqualTo(422);
        assertThat(tooLarge.detail()).isEqualTo("The limit of the image frames must be 1 to 100000; it is 100001");
        assertThat(changed.get("files").toString()).isEqualTo("{\"maxFileBytes\":1073741824,"
                + "\"maxImagePixels\":67108864,\"maxImageSide\":256,\"maxImageFrames\":1000}");
        assertThat(this.settings.fileLimits()).isEqualTo(new FileLimits(1_073_741_824L, 67_108_864L, 256, 1_000));
        assertThat(admin.send("GET", "/api/v1/security-events?kind=SETTINGS_CHANGED&limit=200", null).body())
                .contains("\"setting\":\"files.max-image-side\",\"value\":\"256\"");
        admin.send("PATCH", "/api/v1/server/settings", HttpTestClient.json(Map.of("files", Map.of("maxFileBytes",
                67_108_864L, "maxImageSide", 16_384))));
        assertThat(this.settings.fileLimits()).isEqualTo(FileLimits.DEFAULTS);
    }
}
