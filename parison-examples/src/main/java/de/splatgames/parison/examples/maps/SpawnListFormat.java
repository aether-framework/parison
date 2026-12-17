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

package de.splatgames.parison.examples.maps;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.examples.maps.api.MapsApi;
import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.examples.maps.api.SpawnKind;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The export format of the example map editor: one line per spawn point, followed by what the contributed spawn
 * kinds say about it.
 *
 * <p>The format always writes the one file {@code spawns.txt}. It reads such files back, taking the first two words of
 * every line as the spawn point's id and kind and leaving out what contributions added, and it recognizes text files
 * whose first line looks like that, so a team can bring its spawn lists into a project.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SpawnListFormat implements DocumentFormat<SpawnMap> {

    /**
     * Creates the format.
     */
    public SpawnListFormat() {
    }

    /**
     * Returns the name of the format.
     *
     * @return {@code spawn-list}
     */
    @NotNull
    @Override
    public String name() {
        return "spawn-list";
    }

    /**
     * Returns the name users see.
     *
     * @return {@code Spawn list}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Spawn list";
    }

    // @start region="exportShape"
    /**
     * Declares that the format always writes one file.
     *
     * @return the file {@code spawns.txt}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file("spawns.txt");
    }
    // @end

    // @start region="fileRecognition"
    /**
     * Recognizes text files whose first line is a spawn point.
     *
     * @return files ending in {@code .txt} whose first line has an id and a kind
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("txt")
                .sniff(head -> head.firstLine().matches("\\S+ \\S+( .*)?")));
    }
    // @end

    // @start region="formatRefusal"
    /**
     * Refuses a spawn map whose ids the list cannot hold: its columns are separated by spaces.
     *
     * @param content the spawn map
     * @return why the list cannot hold the map, or empty if it can
     */
    @NotNull
    @Override
    public Optional<FormatRefusal> refusal(@NotNull final SpawnMap content) {
        for (final Spawn spawn : content.spawns()) {
            if (spawn.id().contains(" ")) {
                return Optional.of(FormatRefusal.of(
                        "A spawn list separates its columns by spaces, so it cannot hold an id with a space.",
                        Map.of("de", "Eine Spawn-Liste trennt ihre Spalten durch Leerzeichen, darum kann sie keine "
                                        + "ID mit Leerzeichen enthalten.",
                                "ja", "スポーンリストは列を空白で区切るため、空白を含む ID は書けません。")));
            }
        }
        return Optional.empty();
    }
    // @end

    /**
     * Tells that the format can be read back.
     *
     * @return {@code true}
     */
    @Override
    public boolean canRead() {
        return true;
    }

    /**
     * Reads {@code spawns.txt}: the first two words of each non-blank line are a spawn point's id and kind.
     *
     * @param files   the files
     * @param current the current map, which the file replaces
     * @return the map, or an error naming the line without a kind
     */
    @NotNull
    @Override
    public DataResult<SpawnMap> read(@NotNull final FileSet files, @NotNull final SpawnMap current) {
        final String text = files.text("spawns.txt");
        if (text == null) {
            return DataResult.error("The file spawns.txt is missing");
        }
        final List<Spawn> spawns = new ArrayList<>();
        final String[] lines = text.split("\r\n|\n|\r", -1);
        for (int index = 0; index < lines.length; index++) {
            final String line = lines[index].strip();
            if (line.isEmpty()) {
                continue;
            }
            final String[] words = line.split(" +", 3);
            if (words.length < 2) {
                return DataResult.error("spawns.txt, line " + (index + 1) + ": a spawn point needs an id and a kind");
            }
            spawns.add(new Spawn(words[0], words[1]));
        }
        return DataResult.success(new SpawnMap(spawns));
    }

    /**
     * Writes the map without contributions.
     *
     * @param content the map
     * @return the file {@code spawns.txt}
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final SpawnMap content) {
        return this.write(content, FormatContext.empty());
    }

    // @start region="writeWithContext"
    /**
     * Writes the map, adding what each contributed spawn kind says about each spawn point.
     *
     * @param content the map
     * @param context the contributions of the project
     * @return the file {@code spawns.txt}
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final SpawnMap content, @NotNull final FormatContext context) {
        final StringBuilder text = new StringBuilder();
        for (final Spawn spawn : content.spawns()) {
            text.append(spawn.id()).append(' ').append(spawn.kind());
            for (final Contributed<SpawnKind> kind : context.extensions().of(MapsApi.SPAWN_KINDS)) {
                kind.call(contributed -> contributed.describe(spawn))
                        .ifPresent(description -> text.append(' ').append(description));
            }
            text.append('\n');
        }
        return FileSet.builder().text("spawns.txt", text.toString()).build();
    }
    // @end
}
