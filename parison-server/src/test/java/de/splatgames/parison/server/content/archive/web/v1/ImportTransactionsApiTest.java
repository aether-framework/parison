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

package de.splatgames.parison.server.content.archive.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Unpacks the uploads of both imports before any database transaction begins, so a slow or large upload never holds
 * a database connection while it is inflated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(ImportTransactionsApiTest.Recording.class)
final class ImportTransactionsApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The temporary files, which record whether a transaction was open when each was created.
     */
    @Autowired
    private RecordingTemporaryFiles temporary;

    @Test
    @DisplayName("both imports unpack every entry with no transaction open")
    void unpacksOutsideTransactions() {
        final HttpTestClient person = new HttpTestClient(this.port).loginAsAdministrator();
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Art/logo.png", new byte[] {1, 2, 3});
        files.put("notes.txt", "Remember".getBytes(StandardCharsets.UTF_8));
        final String boundary = "b" + UUID.randomUUID();

        this.temporary.created.clear();
        final HttpTestClient.Answer imported = person.upload("/api/v1/projects/import-files",
                "multipart/form-data; boundary=" + boundary, multipart(boundary, LayoutImportApiTest.zip(files),
                        "{\"Art/logo.png\":\"keep\",\"notes.txt\":\"keep\"}"));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(this.temporary.created).hasSizeGreaterThanOrEqualTo(3).containsOnly(false);

        final byte[] archive = person.download("POST", imported.location() + "/export", null).body();
        this.temporary.created.clear();
        final HttpTestClient.Answer copy = person.upload("/api/v1/projects/import", "application/zip", archive);
        assertThat(copy.status()).as(copy.body()).isEqualTo(201);
        assertThat(this.temporary.created).hasSizeGreaterThanOrEqualTo(3).containsOnly(false);
    }

    /**
     * Writes a multipart body with the ZIP as {@code files} and the choices.
     *
     * @param boundary the boundary
     * @param zip      the ZIP bytes
     * @param choices  the choices as JSON
     * @return the body
     */
    @NotNull
    private static byte[] multipart(@NotNull final String boundary,
                                    @NotNull final byte[] zip,
                                    @NotNull final String choices) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"u.zip\"\r\n"
                + "Content-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(zip);
        body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"choices\"\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n" + choices + "\r\n--" + boundary + "--\r\n")
                .getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Puts the recording temporary files in place of the server's.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Recording {

        /**
         * Returns the recording temporary files.
         *
         * @param data the data directory
         * @return the temporary files every component uses
         */
        @NotNull
        @Bean
        @Primary
        RecordingTemporaryFiles recordingTemporaryFiles(@NotNull final DataDirectory data) {
            return new RecordingTemporaryFiles(data);
        }
    }

    /**
     * Temporary files that record, for each file they create, whether a transaction was open.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class RecordingTemporaryFiles extends TemporaryFiles {

        /**
         * Whether a transaction was open, per created file, in creation order.
         */
        @NotNull
        private final List<Boolean> created = new CopyOnWriteArrayList<>();

        /**
         * Creates the temporary files.
         *
         * @param data the data directory
         */
        RecordingTemporaryFiles(@NotNull final DataDirectory data) {
            super(data);
        }

        /**
         * Creates a file and records whether a transaction is open.
         *
         * @return the file
         */
        @NotNull
        @Override
        public TemporaryFile create() {
            this.created.add(TransactionSynchronizationManager.isActualTransactionActive());
            return super.create();
        }
    }
}
