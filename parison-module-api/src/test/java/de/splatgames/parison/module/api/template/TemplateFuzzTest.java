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

package de.splatgames.parison.module.api.template;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes the folder template reader with arbitrary bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TemplateFuzzTest {

    @FuzzTest(maxDuration = "2m")
    void readingNeverThrowsAndEitherBuildsATemplateOrPlacesEveryProblem(@NotNull final byte[] data) {
        final FolderTemplateCheck fromBytes = FolderTemplate.read(data);
        assertThat(fromBytes.ok()).isEqualTo(fromBytes.problems().isEmpty());

        final String text = new String(data, StandardCharsets.UTF_8);
        final FolderTemplateCheck check = FolderTemplate.read(text);
        final long lines = text.chars().filter(character -> character == '\n' || character == '\r').count() + 1;
        TemplateProblem previous = null;
        for (final TemplateProblem problem : check.problems()) {
            assertThat(problem.line()).isBetween(1, (int) Math.max(lines, 1) + 1);
            assertThat(problem.message()).isNotBlank();
            assertThat(problem.path().isEmpty() || problem.path().startsWith("/")).isTrue();
            if (previous != null) {
                assertThat(problem.line() > previous.line() || (problem.line() == previous.line()
                        && problem.column() >= previous.column())).isTrue();
            }
            previous = problem;
        }
        if (check.ok()) {
            final FolderTemplate template = check.require();
            assertThat(template.folderCount()).isBetween(1, FolderTemplate.MAX_FOLDERS);
            assertThat(depth(template.folders())).isLessThanOrEqualTo(FolderTemplate.MAX_DEPTH);
            final List<String> names = new ArrayList<>();
            template.folders().forEach(folder -> names.add(TemplateReader.key(folder.name().text())));
            assertThat(names).doesNotHaveDuplicates();
        }
    }

    /**
     * Measures how deep folders nest.
     *
     * @param folders the folders of one place
     * @return the depth, 0 for no folders
     */
    private static int depth(@NotNull final List<FolderTemplate.Folder> folders) {
        int deepest = 0;
        for (final FolderTemplate.Folder folder : folders) {
            deepest = Math.max(deepest, 1 + depth(folder.folders()));
        }
        return deepest;
    }
}
