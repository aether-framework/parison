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
package de.splatgames.parison.server.content.document.following.chorus;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.data.DataFixers;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.StringNode;

/**
 * Songs with verses, medleys stored in parts, and scores that hold a row for every verse of both.
 *
 * <p>A verse can make the follower fail: {@value #PART} when the song is read, {@value #FOLLOW} when a score follows
 * and {@value #UNFIT} with a row that cannot be stored. The system property {@value #BROKEN} breaks every follower
 * until it is cleared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ChorusModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.chorus");

    /**
     * A song.
     */
    @NotNull
    public static final DocumentType<Song> SONGS = DocumentType.of(ID, "song", Song.class);

    /**
     * A song stored in parts.
     */
    @NotNull
    public static final DocumentType<Medley> MEDLEYS = DocumentType.of(ID, "medley", Medley.class);

    /**
     * A score.
     */
    @NotNull
    public static final DocumentType<Score> SCORES = DocumentType.of(ID, "score", Score.class);

    /**
     * Asks for the rows of a song without changing it.
     */
    @NotNull
    public static final ActionRef<Verse, Done> REFRESH = ActionRef.of(ID, "refresh", 1, Verse.class, Done.class);

    /**
     * Changes a verse of a song.
     */
    @NotNull
    public static final ActionRef<Verse, Done> SING = ActionRef.of(ID, "sing", 1, Verse.class, Done.class);

    /**
     * The verse that makes reading the song fail.
     */
    public static final String PART = "!part";

    /**
     * The verse that makes following the song fail.
     */
    public static final String FOLLOW = "!follow";

    /**
     * The verse whose row cannot be stored.
     */
    public static final String UNFIT = "!unfit";

    /**
     * What a verse starts with that makes following the song take as many milliseconds as the rest of it says.
     */
    public static final String SLOW = "!slow";

    /**
     * The verse that makes following the song take as long as the system property {@value #HANGING} is {@code true},
     * whoever interrupts it.
     */
    public static final String HANG = "!hang";

    /**
     * What a verse starts with that makes a file the cover of the score; the rest of it is the file's id.
     */
    public static final String COVER = "cover:";

    /**
     * The system property that keeps {@value #HANG} from ending.
     */
    public static final String HANGING = "parison.test.chorus.hanging";

    /**
     * The system property that breaks every follower while it is {@code true}.
     */
    public static final String BROKEN = "parison.test.chorus.broken";

    /**
     * Creates the module.
     */
    public ChorusModule() {
        // Nothing to initialize.
    }

    /**
     * Defines the module.
     *
     * @param module the module specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        final DataVersion first = new DataVersion(1);
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Chorus");
        module.document(SONGS).data(first, DataFixers.none(first)).initial(() -> new Song("", Map.of()));
        module.document(MEDLEYS).data(first, DataFixers.none(first)).initial(() -> new Medley(Map.of()))
                .parts(DocumentParts.<Medley, Medley>of(Medley.class, medley -> PartedContent.builder(medley).build(),
                        PartedContent::head).withKind(PartKind.of("leaves", Leaves.class)));
        module.document(SCORES).data(first, DataFixers.none(first)).initial(() -> new Score("", List.of()))
                .followsContent(new Copyist());
        module.action(REFRESH, ChorusModule::refresh).title("Refresh a song").intent(ToolIntent.READ);
        module.action(SING, ChorusModule::sing).title("Change a verse").intent(ToolIntent.CHANGE);
    }

    /**
     * Asks for the rows of a song.
     *
     * @param call the call
     * @return that it was asked
     */
    @NotNull
    private static Done refresh(@NotNull final ActionCall<Verse> call) {
        call.edits().follow(DocumentRef.of(call.input().song()));
        return new Done("asked");
    }

    /**
     * Changes a verse of a song.
     *
     * @param call the call
     * @return the new text
     */
    @NotNull
    private static Done sing(@NotNull final ActionCall<Verse> call) {
        call.edits().set(DocumentRef.of(call.input().song()), DocumentPath.parse("/verses/" + call.input().verse()),
                null, StringNode.valueOf(call.input().text()));
        return new Done(call.input().text());
    }

    /**
     * A song.
     *
     * @param note   a note no score cares about
     * @param verses the verses by their key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Song(@NotNull String note, @NotNull Map<String, String> verses) {
    }

    /**
     * A song whose verses lie in its head.
     *
     * @param verses the verses by their key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Medley(@NotNull Map<String, String> verses) {
    }

    /**
     * A part no medley has.
     *
     * @param count unused
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Leaves(int count) {
    }

    /**
     * A score.
     *
     * @param title a title people write
     * @param rows  a row per verse; a verse that is gone keeps its row, set aside
     * @param cover a file a song brings along, or empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Score(@NotNull String title, @NotNull List<Row> rows, @NotNull Optional<AssetRef> cover) {

        /**
         * Creates a score without a cover.
         *
         * @param title a title people write
         * @param rows  a row per verse
         */
        public Score(@NotNull final String title, @NotNull final List<Row> rows) {
            this(title, rows, Optional.empty());
        }

        /**
         * Returns the rows of a song that are not set aside.
         *
         * @param song the id of the song
         * @return the texts by verse
         */
        @NotNull
        public Map<String, String> of(@NotNull final String song) {
            final Map<String, String> texts = new TreeMap<>();
            this.rows.stream().filter(row -> row.song().equals(song) && !row.aside())
                    .forEach(row -> texts.put(row.verse(), row.text()));
            return texts;
        }
    }

    /**
     * A verse in a score.
     *
     * @param song  the id of the song
     * @param verse the key of the verse
     * @param text  the text
     * @param aside whether the verse is gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull String song, @NotNull String verse, @NotNull String text, boolean aside) {
    }

    /**
     * What a score needs of a song.
     *
     * @param verses the verses by their key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Lyrics(@NotNull Map<String, String> verses) {
    }

    /**
     * A verse an action works on.
     *
     * @param song  the id of the song
     * @param verse the key of the verse
     * @param text  the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Verse(@ToolField("The song") @NotNull String song, @ToolField("The verse") @NotNull String verse,
                        @ToolField("The text") @NotNull String text) {
    }

    /**
     * What an action says.
     *
     * @param text the answer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Done(@ToolField("The answer") @NotNull String text) {
    }

    /**
     * Copies the verses of songs into scores.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Copyist implements ContentFollower<Score, Lyrics> {

        /**
         * Creates the follower.
         */
        Copyist() {
            // Nothing to initialize.
        }

        /**
         * Returns the verses of a song or medley.
         *
         * @param owner      the owner
         * @param extensions unused
         * @return the verses, or empty for any other document
         */
        @NotNull
        @Override
        public Optional<Lyrics> part(@NotNull final StoredDocument owner, @NotNull final Extensions extensions) {
            final Optional<Lyrics> lyrics = owner.content(SONGS).map(song -> new Lyrics(song.verses()))
                    .or(() -> owner.content(MEDLEYS).map(medley -> new Lyrics(medley.verses())));
            if (Boolean.getBoolean(BROKEN) || lyrics.filter(found -> found.verses().containsValue(PART)).isPresent()) {
                throw new IllegalStateException("The song cannot be read");
            }
            return lyrics;
        }

        /**
         * Copies the verses into the score.
         *
         * @param content the score
         * @param owner   the song
         * @param part    its verses
         * @return the score in step
         */
        @NotNull
        @Override
        public Score follow(@NotNull final Score content, @NotNull final DocumentRef owner,
                            @NotNull final Lyrics part) {
            if (part.verses().containsValue(FOLLOW)) {
                throw new IllegalStateException("The score cannot follow");
            }
            part.verses().values().forEach(Copyist::dawdle);
            final Map<String, String> left = new TreeMap<>(part.verses());
            final List<Row> rows = new ArrayList<>();
            for (final Row row : content.rows()) {
                if (row.song().equals(owner.id())) {
                    final String text = left.remove(row.verse());
                    rows.add(new Row(row.song(), row.verse(), text == null ? row.text() : text(text), text == null));
                } else {
                    rows.add(row);
                }
            }
            left.forEach((verse, text) -> rows.add(new Row(owner.id(), verse, text(text), false)));
            return new Score(content.title(), rows, part.verses().values().stream()
                    .filter(verse -> verse.startsWith(COVER)).map(verse -> AssetRef.of(UUID.fromString(
                            verse.substring(COVER.length())))).findFirst().or(content::cover));
        }

        /**
         * Takes the time a verse asks for.
         *
         * @param verse the verse
         */
        private static void dawdle(@NotNull final String verse) {
            if (verse.startsWith(SLOW)) {
                try {
                    Thread.sleep(Long.parseLong(verse.substring(SLOW.length())));
                } catch (final InterruptedException interrupted) {
                    throw new IllegalStateException("Nobody waits for the score any more", interrupted);
                }
            }
            while (verse.equals(HANG) && Boolean.getBoolean(HANGING)) {
                LockSupport.parkNanos(1_000_000);
                // Whoever interrupts it, it goes on.
                Thread.interrupted();
            }
        }

        /**
         * Returns the text of a row.
         *
         * @param verse the verse
         * @return the text, or {@code null}, which no row can be stored with, for {@value ChorusModule#UNFIT}
         */
        @Nullable
        private static String text(@NotNull final String verse) {
            return UNFIT.equals(verse) ? null : verse;
        }
    }
}
