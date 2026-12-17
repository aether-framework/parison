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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.story.api.StoryApi;
import de.splatgames.parison.story.api.reading.Reading;
import de.splatgames.parison.story.api.reading.Surroundings;
import de.splatgames.parison.story.api.story.StoryContent;
import de.splatgames.parison.story.reading.ProjectSurroundings;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Puts a file about the story into the export of the project, in the place of the story document.
 *
 * <p>An export holds one Markdown file per document, so whoever wants more than one of them takes
 * {@link #ALL}, which writes them into a folder of the story's name.
 *
 * <p>The file is made from the story, its points and its arcs together. It is written in English: an export of the
 * project has no language. A person who wants another one, or only this file, uses {@link StoryExport}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StoryFormat implements DocumentFormat<StoryContent> {

    /**
     * Writes everything about the story. The first format of a story: it is used where nobody chose one.
     */
    @NotNull
    public static final StoryFormat BIBLE = new StoryFormat("bible", List.of(StoryFile.BIBLE),
            text("Story bible", "Story-Bibel", "ストーリーバイブル"),
            text("Everything written about the story, to read in one go.",
                    "Alles, was über die Geschichte geschrieben ist, zum Lesen am Stück.",
                    "物語について書かれたすべてを、続けて読める形で。"));

    /**
     * Writes what the story is about.
     */
    @NotNull
    public static final StoryFormat PITCH = new StoryFormat("pitch", List.of(StoryFile.PITCH),
            text("Pitch", "Pitch", "企画の紹介"),
            text("What the story is about, on a page.", "Worum es in der Geschichte geht, auf einer Seite.",
                    "物語の内容を1ページで。"));

    /**
     * Writes how far the story is.
     */
    @NotNull
    public static final StoryFormat STATUS = new StoryFormat("status", List.of(StoryFile.STATUS),
            text("Status overview", "Stand der Geschichte", "物語の進み具合"),
            text("What is settled, what is open and what is worth a look.",
                    "Was feststeht, was offen ist und was einen Blick wert ist.",
                    "決まったこと、まだのこと、見ておきたいところ。"));

    /**
     * Writes the three files into a folder.
     */
    @NotNull
    public static final StoryFormat ALL = new StoryFormat("all",
            List.of(StoryFile.PITCH, StoryFile.BIBLE, StoryFile.STATUS),
            text("Pitch, story bible and status overview", "Pitch, Story-Bibel und Stand der Geschichte",
                    "企画の紹介、ストーリーバイブル、物語の進み具合"),
            text("All three files in one folder.", "Alle drei Dateien in einem Ordner.",
                    "3つのファイルを1つのフォルダーに。"));

    /**
     * The name the format is chosen by.
     */
    private final String name;

    /**
     * The files the format writes.
     */
    private final List<StoryFile> files;

    /**
     * The name people see.
     */
    private final LocalizedText title;

    /**
     * What the file is for.
     */
    private final LocalizedText purpose;

    /**
     * Creates a format.
     *
     * @param name    the name it is chosen by
     * @param files   the files it writes; several go into a folder
     * @param title   the name people see
     * @param purpose what the file is for
     */
    private StoryFormat(@NotNull final String name,
                        @NotNull @Unmodifiable final List<StoryFile> files,
                        @NotNull final LocalizedText title,
                        @NotNull final LocalizedText purpose) {
        this.name = name;
        this.files = files;
        this.title = title;
        this.purpose = purpose;
    }

    /**
     * Makes a text in the three languages of the module.
     *
     * @param english  the English words
     * @param german   the German words
     * @param japanese the Japanese words
     * @return the text
     */
    @NotNull
    private static LocalizedText text(@NotNull final String english,
                                      @NotNull final String german,
                                      @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * Returns the name the format is chosen by.
     *
     * @return {@code bible}, {@code pitch} or {@code status}
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Returns the name people see.
     *
     * @return the English name
     */
    @NotNull
    @Override
    public String displayName() {
        return this.title.text();
    }

    /**
     * Returns the translations of the name.
     *
     * @return the names by language
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return this.title.translations();
    }

    /**
     * Returns what the file is for.
     *
     * @return the English sentence
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of(this.purpose.text());
    }

    /**
     * Returns the translations of what the file is for.
     *
     * @return the sentences by language
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return this.purpose.translations();
    }

    /**
     * Writes the file from the story document alone, without points and arcs.
     *
     * @param content the story document
     * @return the file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final StoryContent content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes the file from the story document and the points and arcs of the project.
     *
     * @param content the story document
     * @param context the project, its services and its files
     * @return the file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final StoryContent content, @NotNull final FormatContext context) {
        Objects.requireNonNull(content, "content");
        final ProjectDocuments project = context.project();
        final ProjectDocument<StoryContent> story = new ProjectDocument<>(StoryApi.STORY, project
                .documents(StoryApi.STORY).stream().map(ProjectDocument::id).findFirst().orElse("story"), "", content);
        final List<ListedDocument> characters = project.documents(NpcApi.CHARACTER).stream()
                .map(character -> new ListedDocument(NpcApi.CHARACTER, character.id(), character.name())).toList();
        final Surroundings surroundings = characters.isEmpty() ? ProjectSurroundings.of(context.services())
                : ProjectSurroundings.of(context.services(), characters);
        final Reading reading = Reading.of(story, project.documents(StoryApi.POINT),
                project.documents(StoryApi.ARC), surroundings);
        final StorySource source = StorySource.of(reading);
        final FileSet.Builder written = FileSet.builder();
        for (final StoryFile file : this.files) {
            written.text(file.path(), file.write(source, FileLanguage.ENGLISH).text());
        }
        return written.build();
    }

    /**
     * Describes what the format writes.
     *
     * @return the single file, or a folder if there are several
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return this.files.size() == 1 ? ExportShape.file(this.files.getFirst().path()) : ExportShape.directory();
    }
}
