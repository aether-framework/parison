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

package de.splatgames.parison.story.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.story.StoryModule;
import de.splatgames.parison.story.StoryProject;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.story.StoryContent;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link StoryFormat}: the files of the story in an export of the project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoryFormatTest {

    /**
     * Created by the test engine.
     */
    StoryFormatTest() {
    }

    /**
     * Checks that a format reads the moments, the arcs and the names around the story document it writes.
     */
    @Test
    @DisplayName("the files of an export hold the whole story of the project")
    void writesTheWholeProject() {
        final StoryProject project = StoryCases.written();
        final FormatContext context = FormatContext.of(Extensions.none(), project.held(), project.services());

        assertThat(List.of("bible", "pitch", "status")).allSatisfy(name -> {
            final StoryFile file = StoryFile.valueOf(name.toUpperCase(Locale.ROOT));
            final FileSet files = ModuleTester.of(StoryModule.class).export(StoryApi.STORY, name,
                    story(project), context);

            assertThat(files.paths()).containsExactly(file.path());
            assertThat(files.text(file.path())).isEqualTo(file.write(StoryCases.source("written"),
                    FileLanguage.ENGLISH).text());
        });
    }

    /**
     * Checks that the three files can be had in one export.
     */
    @Test
    @DisplayName("one format writes all three files into a folder")
    void writesAllFilesIntoOneFolder() {
        final StoryProject project = StoryCases.written();
        final FormatContext context = FormatContext.of(Extensions.none(), project.held(), project.services());

        final FileSet files = ModuleTester.of(StoryModule.class).export(StoryApi.STORY, "all", story(project),
                context);

        assertThat(files.paths()).containsExactlyInAnyOrder("pitch.md", "story-bible.md", "status.md");
        for (final StoryFile file : StoryFile.values()) {
            assertThat(files.text(file.path())).isEqualTo(file.write(StoryCases.source("written"),
                    FileLanguage.ENGLISH).text());
        }
    }

    /**
     * Checks that a format without a project writes the document it was given.
     */
    @Test
    @DisplayName("without a project the file holds the story document alone")
    void writesTheDocumentAlone() {
        final FileSet files = StoryFormat.BIBLE.write(story(StoryCases.written()));

        assertThat(files.text("story-bible.md")).contains("A lamplighter learns why the dark was chosen.")
                .doesNotContain("Evening round");
    }

    /**
     * Checks the names and the shape of the formats.
     */
    @Test
    @DisplayName("each format names its file and speaks three languages")
    void describesItself() {
        assertThat(List.of(StoryFormat.BIBLE, StoryFormat.PITCH, StoryFormat.STATUS,
                StoryFormat.ALL)).allSatisfy(format -> {
            assertThat(format.displayNameTranslations()).containsOnlyKeys("de", "ja");
            assertThat(format.descriptionTranslations()).containsOnlyKeys("de", "ja");
            assertThat(format.description()).isPresent();
        });
        assertThat(StoryFormat.BIBLE.shape()).isEqualTo(ExportShape.file("story-bible.md"));
        assertThat(StoryFormat.PITCH.shape()).isEqualTo(ExportShape.file("pitch.md"));
        assertThat(StoryFormat.STATUS.shape()).isEqualTo(ExportShape.file("status.md"));
        assertThat(StoryFormat.ALL.shape()).isEqualTo(ExportShape.directory());
    }

    /**
     * Returns the story document of a project.
     *
     * @param project the project
     * @return its content
     */
    @NotNull
    private static StoryContent story(@NotNull final StoryProject project) {
        return project.held().documents(StoryApi.STORY).getFirst().content();
    }
}
