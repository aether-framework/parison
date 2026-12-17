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

package de.splatgames.parison.server.content.archive.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.web.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Bounds what imports read into memory: the files handed to modules, which read them from memory, and the entries of
 * Parison's own data, which are parsed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImportBudgetsTest {

    /**
     * The data directory of a test.
     */
    @TempDir
    Path data;

    @Test
    @DisplayName("a document's files go to its module only within the budget of one document and of all together")
    void boundsWhatModulesRead() {
        assertThat(LayoutImport.readProblem(100, 0, 100, 1_000)).isNull();
        assertThat(LayoutImport.readProblem(101, 0, 100, 1_000)).isEqualTo("The files have 101 bytes, more than the "
                + "100 bytes a module reads at once; keep or skip them");
        assertThat(LayoutImport.readProblem(100, 900, 100, 1_000)).isNull();
        assertThat(LayoutImport.readProblem(100, 901, 100, 1_000)).startsWith("The documents of this upload have "
                + "more than 1000 bytes together");
        assertThat(LayoutImport.MAX_DOCUMENT_BYTES).isEqualTo(67_108_864L);
        assertThat(LayoutImport.MAX_READ_BYTES).isEqualTo(268_435_456L);
    }

    @Test
    @DisplayName("an entry of Parison's own data is read only within its bound")
    void boundsDataEntries() throws IOException {
        final TemporaryFiles temporary = new TemporaryFiles(new DataDirectory(this.data.toString()));
        try (TemporaryFile entry = temporary.copy(new ByteArrayInputStream(new byte[11]), 100)) {
            assertThat(ArchiveService.bytesOf(entry, 11)).hasSize(11);
            assertThatThrownBy(() -> ArchiveService.bytesOf(entry, 10)).isInstanceOf(ApiException.class)
                    .hasMessageStartingWith("An entry of Parison's own data has 11 bytes, more than 10");
        }
        assertThat(ArchiveService.bytesOf(null, 10)).isNull();
        assertThat(ArchiveService.MAX_DATA_BYTES).isEqualTo(67_108_864);
    }
}
