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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Encrypts the secrets the server stores in its database: the email server's password now, the sign-in providers'
 * client secrets and second-factor seeds later.
 *
 * <h2>The key</h2>
 * <p>The key lives outside the database, so a copy of the database alone reveals no secret. It is the property
 * {@code parison.secret-key} (environment variable {@code PARISON_SECRET_KEY}): either 32 bytes in Base64, used as
 * they are, or any text of at least {@value #MIN_PASSPHRASE} characters, from which a key is derived with
 * PBKDF2-HMAC-SHA256. Without the property, the key is read from the file {@code parison.secret-key-file} (default
 * {@code data/secret.key}); when that file does not exist, the first encryption creates it with a random key,
 * readable only by its owner where the file system allows it. <strong>Losing the key loses every stored
 * secret</strong>; they then have to be entered again.
 *
 * <h2>The format</h2>
 * <p>AES-256-GCM with a random 96-bit nonce per value and the value's purpose (for example
 * {@code setting:smtp.password}) as associated data, so a sealed value cannot be moved to another field. The sealed
 * text is {@code v1.} followed by the Base64url text of nonce, ciphertext and tag.
 *
 * <p>The component is thread-safe; the key is loaded once, on first use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SecretCipher {

    /**
     * The shortest passphrase accepted as {@code parison.secret-key}.
     */
    public static final int MIN_PASSPHRASE = 16;

    /**
     * The start of every sealed value; a later format gets another.
     */
    private static final String VERSION = "v1.";

    /**
     * The length of the GCM nonce in bytes.
     */
    private static final int NONCE_BYTES = 12;

    /**
     * The length of the GCM tag in bits.
     */
    private static final int TAG_BITS = 128;

    /**
     * The PBKDF2 iterations that derive a key from a passphrase.
     */
    private static final int ITERATIONS = 600_000;

    /**
     * The fixed salt of the passphrase derivation; the passphrase itself is the secret.
     */
    private static final byte[] SALT = "parison secret key".getBytes(StandardCharsets.UTF_8);

    /**
     * The random source of keys and nonces.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * The configured key text, or blank to use the key file.
     */
    @NotNull
    private final String configured;

    /**
     * The key file used without a configured key.
     */
    @NotNull
    private final Path keyFile;

    /**
     * The loaded key, or {@code null} before the first use.
     */
    @Nullable
    private volatile SecretKey key;

    /**
     * Creates the cipher.
     *
     * @param configured the configured key text, blank to use the key file
     * @param keyFile    the key file used without a configured key
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecretCipher(@NotNull @Value("${parison.secret-key:}") final String configured,
                        @NotNull @Value("${parison.secret-key-file:data/secret.key}") final String keyFile) {
        this.configured = Objects.requireNonNull(configured, "configured").strip();
        this.keyFile = Path.of(Objects.requireNonNull(keyFile, "keyFile"));
    }

    /**
     * Seals a secret.
     *
     * @param purpose what the secret is for, bound to the sealed text, for example {@code setting:smtp.password}
     * @param secret  the secret
     * @return the sealed text, starting with {@code v1.}
     * @throws IllegalStateException if the key cannot be loaded or created
     * @throws NullPointerException  if an argument is {@code null}
     */
    @NotNull
    public String seal(@NotNull final String purpose, @NotNull final String secret) {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(secret, "secret");
        final byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, this.key(), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            final byte[] sealed = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            final byte[] whole = new byte[NONCE_BYTES + sealed.length];
            System.arraycopy(nonce, 0, whole, 0, NONCE_BYTES);
            System.arraycopy(sealed, 0, whole, NONCE_BYTES, sealed.length);
            return VERSION + Base64.getUrlEncoder().withoutPadding().encodeToString(whole);
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("AES-GCM is required by every Java runtime", exception);
        }
    }

    /**
     * Opens a sealed secret.
     *
     * @param purpose what the secret is for, the same as when it was sealed
     * @param sealed  the sealed text
     * @return the secret
     * @throws IllegalStateException if the text was not sealed with this key and purpose, or was changed
     * @throws NullPointerException  if an argument is {@code null}
     */
    @NotNull
    public String open(@NotNull final String purpose, @NotNull final String sealed) {
        Objects.requireNonNull(purpose, "purpose");
        if (!Objects.requireNonNull(sealed, "sealed").startsWith(VERSION)) {
            throw new IllegalStateException("A stored secret has an unknown format");
        }
        try {
            final byte[] whole = Base64.getUrlDecoder().decode(sealed.substring(VERSION.length()));
            if (whole.length <= NONCE_BYTES) {
                throw new IllegalStateException("A stored secret is cut off");
            }
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, this.key(), new GCMParameterSpec(TAG_BITS, whole, 0, NONCE_BYTES));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(whole, NONCE_BYTES, whole.length - NONCE_BYTES),
                    StandardCharsets.UTF_8);
        } catch (final IllegalArgumentException | GeneralSecurityException exception) {
            throw new IllegalStateException("A stored secret cannot be opened with the server's secret key; the key "
                    + "changed or the value was altered. Enter the secret again.", exception);
        }
    }

    /**
     * Returns the key, loading or creating it on first use.
     *
     * @return the key
     * @throws IllegalStateException if the key cannot be loaded or created
     */
    @NotNull
    private SecretKey key() {
        final SecretKey loaded = this.key;
        if (loaded != null) {
            return loaded;
        }
        synchronized (this) {
            if (this.key == null) {
                this.key = this.load();
            }
            return Objects.requireNonNull(this.key);
        }
    }

    /**
     * Loads the configured key, or the key file, creating it if needed.
     *
     * @return the key
     * @throws IllegalStateException if the configured key is too short or the file cannot be read or written
     */
    @NotNull
    private SecretKey load() {
        if (!this.configured.isEmpty()) {
            return fromText(this.configured, "parison.secret-key");
        }
        try {
            if (Files.notExists(this.keyFile)) {
                this.create();
            }
            return fromText(Files.readString(this.keyFile, StandardCharsets.UTF_8).strip(), this.keyFile.toString());
        } catch (final IOException exception) {
            throw new IllegalStateException("Cannot read or create the secret key file " + this.keyFile.toAbsolutePath()
                    + "; set parison.secret-key or make the directory writable", exception);
        }
    }

    /**
     * Creates the key file with a random key, readable only by its owner where possible.
     *
     * @throws IOException if the file cannot be written
     */
    private void create() throws IOException {
        final Path parent = this.keyFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        final String text = Base64.getEncoder().encodeToString(random) + "\n";
        try {
            if (this.keyFile.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createFile(this.keyFile, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));
            } else {
                Files.createFile(this.keyFile);
            }
            Files.writeString(this.keyFile, text, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (final FileAlreadyExistsException exception) {
            // Another process created it in the meantime; the caller reads that one.
            return;
        }
    }

    /**
     * Turns key text into a key: 32 bytes in Base64, or a passphrase.
     *
     * @param text  the key text
     * @param where where the text came from, for the message
     * @return the key
     * @throws IllegalStateException if the text is shorter than {@value #MIN_PASSPHRASE} characters
     */
    @NotNull
    private static SecretKey fromText(@NotNull final String text, @NotNull final String where) {
        final byte[] decoded = decodeOrNull(text);
        if (decoded != null && decoded.length == 32) {
            return new SecretKeySpec(decoded, "AES");
        }
        if (text.length() < MIN_PASSPHRASE) {
            throw new IllegalStateException("The secret key from " + where + " is too short; use 32 random bytes in "
                    + "Base64 or a passphrase of at least " + MIN_PASSPHRASE + " characters");
        }
        final char[] characters = text.toCharArray();
        try {
            final SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            final byte[] derived = factory.generateSecret(new PBEKeySpec(characters, SALT, ITERATIONS, 256))
                    .getEncoded();
            return new SecretKeySpec(derived, "AES");
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 is required by every Java runtime", exception);
        } finally {
            Arrays.fill(characters, '\0');
        }
    }

    /**
     * Decodes Base64 text.
     *
     * @param text the text
     * @return the bytes, or {@code null} if the text is no Base64
     */
    @Nullable
    private static byte[] decodeOrNull(@NotNull final String text) {
        try {
            return Base64.getDecoder().decode(text);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }
}
