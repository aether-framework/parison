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

package de.splatgames.parison.server.platform.mcp.content.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A document's address reads back as what it was written from, for any file path a format may write, and every text
 * that is not exactly such an address reads as no address, so it can only ever be a missing resource.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentAddressTest {

    /**
     * Characters file paths are drawn from: plain, reserved in URIs, escapes, non-ASCII and controls.
     */
    @NotNull
    private static final String CHARACTERS = "abcXYZ019-._~ %#?&=+;:@!$'()*,[]\\äß日本\u0000\n";

    /**
     * Returns the seeds of the round trip.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return LongStream.rangeClosed(1, 400);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an address reads back as itself, file paths of any characters included")
    void roundTrip(final long seed) {
        final Random random = new Random(seed);
        final UUID project = new UUID(random.nextLong(), random.nextLong());
        final UUID document = new UUID(random.nextLong(), random.nextLong());
        final StringBuilder file = new StringBuilder();
        final int segments = 1 + random.nextInt(3);
        for (int segment = 0; segment < segments; segment++) {
            if (segment > 0) {
                file.append('/');
            }
            final int length = 1 + random.nextInt(8);
            for (int index = 0; index < length; index++) {
                file.append(CHARACTERS.charAt(random.nextInt(CHARACTERS.length())));
            }
        }
        final DocumentAddress json = DocumentAddress.json(project, document);
        final DocumentAddress format = json.inFormat("csv-" + random.nextInt(9));
        final DocumentAddress inFile = format.file(file.toString());

        for (final DocumentAddress address : new DocumentAddress[] {json, format, inFile}) {
            assertThat(DocumentAddress.parse(address.uri())).contains(address);
            assertThat(address.toUri().toString()).isEqualTo(address.uri());
        }
    }

    @Test
    @DisplayName("texts that are not exactly a document address are no address")
    void malformed() {
        final String project = "019a0000-0000-7000-8000-000000000001";
        final String document = "019a0000-0000-7000-8000-000000000002";
        final String base = "parison://projects/" + project + "/documents/" + document;
        assertThat(DocumentAddress.parse(base)).isPresent();
        for (final String text : new String[] {
                base.toUpperCase(Locale.ROOT),
                "parison://projects/" + project.toUpperCase(Locale.ROOT) + "/documents/" + document,
                base + "/",
                base + "/formats/",
                base + "/formats/CSV",
                base + "/formats/csv/",
                base + "/formats/csv/a%2",
                base + "/formats/csv/a%zz",
                base + "/formats/csv/%C3%28",
                base + "/formats/csv/a%2Fb",
                base + "/formats/csv/a//b",
                base + "?x=1",
                base + "#x",
                "parison://projects/" + project + "/modules/test.desk/notes/" + document + ".txt",
                "https://example.com/" + base}) {
            assertThat(DocumentAddress.parse(text)).as(text).isEmpty();
        }
    }
}
