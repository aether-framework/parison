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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks that secrets are sealed with AES-GCM, bound to their purpose and key, and that the key file is created once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretCipherTest {

    /**
     * A key of 32 bytes in Base64.
     */
    private static final String KEY = "dGVzdC1rZXktb2YtdGhlLXNlcnZlci10ZXN0cy0zMmI=";

    @Test
    @DisplayName("a sealed secret opens with the same key and purpose, and each sealing differs")
    void roundTrips(@NotNull @TempDir final Path directory) {
        final SecretCipher cipher = new SecretCipher(KEY, directory.resolve("unused.key").toString());
        final String first = cipher.seal("setting:smtp.password", "hunter2 🔑");
        final String second = cipher.seal("setting:smtp.password", "hunter2 🔑");

        assertThat(first).startsWith("v1.").isNotEqualTo(second).doesNotContain("hunter2");
        assertThat(cipher.open("setting:smtp.password", first)).isEqualTo("hunter2 🔑");
        assertThat(cipher.open("setting:smtp.password", second)).isEqualTo("hunter2 🔑");
        assertThat(directory.resolve("unused.key")).doesNotExist();
    }

    @Test
    @DisplayName("a sealed secret does not open for another purpose, with another key, or after a change")
    void refusesMismatches(@NotNull @TempDir final Path directory) {
        final SecretCipher cipher = new SecretCipher(KEY, directory.resolve("unused.key").toString());
        final String sealed = cipher.seal("setting:smtp.password", "hunter2");
        final SecretCipher other = new SecretCipher("another passphrase of enough length", "unused");

        assertThatThrownBy(() -> cipher.open("provider:client-secret", sealed))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be opened");
        assertThatThrownBy(() -> other.open("setting:smtp.password", sealed))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be opened");
        final char middle = sealed.charAt(20);
        final String changed = sealed.substring(0, 20) + (middle == 'A' ? 'B' : 'A') + sealed.substring(21);
        assertThatThrownBy(() -> cipher.open("setting:smtp.password", changed))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be opened");
        assertThatThrownBy(() -> cipher.open("setting:smtp.password", "v2.abc"))
                .isInstanceOf(IllegalStateException.class).hasMessage("A stored secret has an unknown format");
        assertThatThrownBy(() -> cipher.open("setting:smtp.password", "v1.AAAA"))
                .isInstanceOf(IllegalStateException.class).hasMessage("A stored secret is cut off");
        assertThatThrownBy(() -> cipher.open("setting:smtp.password", "v1.not*base64"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be opened");
    }

    @Test
    @DisplayName("without a configured key, a random key file is created once and reused")
    void createsTheKeyFile(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = directory.resolve("data").resolve("secret.key");
        final String sealed = new SecretCipher("", file.toString()).seal("purpose", "secret");

        assertThat(file).exists();
        final String text = Files.readString(file, StandardCharsets.UTF_8).strip();
        assertThat(Base64.getDecoder().decode(text)).hasSize(32);
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
                    .isEqualTo("rw-------");
        }
        assertThat(new SecretCipher("  ", file.toString()).open("purpose", sealed)).isEqualTo("secret");
        assertThat(Files.readString(file, StandardCharsets.UTF_8).strip()).isEqualTo(text);
    }

    @Test
    @DisplayName("a passphrase works, and a short configured key is refused")
    void acceptsPassphrases(@NotNull @TempDir final Path directory) {
        final SecretCipher phrase = new SecretCipher("sixteen chars ok", directory.toString());
        assertThat(phrase.open("purpose", phrase.seal("purpose", "secret"))).isEqualTo("secret");

        final SecretCipher tooShort = new SecretCipher("fifteen chars..", directory.toString());
        assertThatThrownBy(() -> tooShort.seal("purpose", "secret")).isInstanceOf(IllegalStateException.class)
                .hasMessage("The secret key from parison.secret-key is too short; use 32 random bytes in Base64 or a "
                        + "passphrase of at least 16 characters");
    }
}
