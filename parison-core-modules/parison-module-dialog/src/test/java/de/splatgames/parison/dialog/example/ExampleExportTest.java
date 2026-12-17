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

package de.splatgames.parison.dialog.example;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.export.DialogJsonFormat;
import de.splatgames.parison.dialog.export.ScreenplayFormat;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.TalkServices;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Tests the exports of the three examples, with their words in English, German and Japanese, against golden files.
 *
 * <p>A golden file that is missing fails the test and leaves the written file under {@code target/golden} to be
 * read through and moved into {@code src/test/resources/export}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("The exports of the examples")
final class ExampleExportTest {

    @ParameterizedTest
    @EnumSource(DialogExample.class)
    @DisplayName("match their golden files byte for byte, in JSON and as a screenplay in every language")
    void matchGolden(@NotNull final DialogExample example) throws IOException {
        final String id = "0193b0a0-0000-7000-8000-00000000e0a1";
        final DialogDocument copied = ExampleCopy.into(Talk.dialog(List.of()), example, "en",
                ExampleCopyTest.numbered()).dialog();
        final DialogDocument dialog = new DialogDocument(example.name().toLowerCase(java.util.Locale.ROOT),
                copied.note(), copied.cast(), copied.unread(), copied.nodes(), copied.unknown());
        final Map<String, Map<String, String>> texts = new HashMap<>();
        example.texts().forEach((slot, words) -> texts.put(slot, all(words)));
        final FormatContext context = FormatContext.of(Extensions.none(), ProjectDocuments.of(List.of(
                new ProjectDocument<>(DialogApi.TYPE, id, example.title().text(), dialog))),
                TalkServices.playing().with(texts));
        final String name = example.name().toLowerCase(java.util.Locale.ROOT);

        final List<String> missing = new ArrayList<>();
        golden(missing, name + ".json", new DialogJsonFormat().write(dialog, context).text("dialog.json"));
        final FileSet screenplay = new ScreenplayFormat().write(dialog, context);
        assertThat(screenplay.paths()).containsExactlyInAnyOrder("de.md", "en.md", "ja.md");
        for (final String language : List.of("en", "de", "ja")) {
            golden(missing, name + "-" + language + ".md", screenplay.text(language + ".md"));
        }
        assertThat(missing).as("golden files that are missing; the written ones are under target/golden").isEmpty();
    }

    /**
     * Returns the words of a text in all three languages.
     *
     * @param words the text
     * @return the words by language tag
     */
    @NotNull
    private static Map<String, String> all(@NotNull final LocalizedText words) {
        final Map<String, String> all = new HashMap<>(words.translations());
        all.put("en", words.text());
        return all;
    }

    /**
     * Compares a written file with its golden file, or writes it under {@code target/golden} if there is none.
     *
     * @param missing the names of missing golden files, to add to
     * @param file    the golden file's name
     * @param written what was written
     * @throws IOException if a file cannot be read or written
     */
    private static void golden(@NotNull final List<String> missing, @NotNull final String file,
                               @NotNull final String written) throws IOException {
        try (InputStream golden = ExampleExportTest.class.getResourceAsStream("/export/" + file)) {
            if (golden == null) {
                final Path out = Path.of("target", "golden", file);
                Files.createDirectories(out.getParent());
                Files.writeString(out, written, StandardCharsets.UTF_8);
                missing.add(file);
                return;
            }
            assertThat(written).isEqualTo(new String(golden.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
