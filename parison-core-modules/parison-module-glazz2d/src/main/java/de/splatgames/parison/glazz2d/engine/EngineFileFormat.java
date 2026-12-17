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
package de.splatgames.parison.glazz2d.engine;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The format "Glazz2D data file": an engine data file written back byte for byte as it was read.
 *
 * <p>It recognizes the engine's files by their names, {@code seasons.json} and {@code weather.json}, and by the start
 * of their content, so they become
 * documents of the module when a game's folder is brought in, and an export writes each as
 * {@code <document name>.json} in the folder it lies in, beside the maps and their world.
 *
 * <p>A file must be UTF-8; reading refuses another encoding with a message, since its bytes could not be written
 * back exactly.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EngineFile
 */
public final class EngineFileFormat implements DocumentFormat<EngineFile> {

    /**
     * The format's name.
     */
    @NotNull
    public static final String NAME = "json";

    /**
     * The path of the one file.
     */
    @NotNull
    public static final String FILE = "data.json";

    /**
     * The names of the files the format recognizes.
     */
    @NotNull
    static final Set<String> NAMES = Set.of("seasons.json", "weather.json");

    /**
     * The bytes of a file's start the recognition reads.
     */
    static final int SNIFF_BYTES = 512;

    /**
     * The start of the engine's weather file: an object whose first member is an object keyed by a season.
     */
    @NotNull
    private static final Pattern WEATHER = Pattern.compile(
            "\\{\\s*\"[^\"]*\"\\s*:\\s*\\{\\s*\"(spring|summer|fall|winter)\"\\s*:");

    /**
     * Creates the format.
     */
    public EngineFileFormat() {
        // Stateless.
    }

    /**
     * Returns the format's name.
     *
     * @return {@value #NAME}
     */
    @NotNull
    @Override
    public String name() {
        return NAME;
    }

    /**
     * Returns the name people pick the format by.
     *
     * @return {@code JSON, as read}
     */
    @NotNull
    @Override
    public String displayName() {
        return "JSON, as read";
    }

    /**
     * Returns the name in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "JSON, wie gelesen", "ja", "JSON（読み込んだまま）");
    }

    /**
     * Describes the format.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("The engine's data file, byte for byte as it was brought in");
    }

    /**
     * Describes the format in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Die Datendatei der Engine, Byte für Byte so, wie sie hereinkam",
                "ja", "取り込んだときのままのエンジンのデータファイル");
    }

    /**
     * Returns the format's shape, one file.
     *
     * @return {@code data.json}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(FILE);
    }

    /**
     * Recognizes the engine's files by name and by the start of their content.
     *
     * @return JSON files named {@code seasons.json} or {@code weather.json} that start as the engine's do
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("json").sniff(SNIFF_BYTES,
                head -> looksLikeEngineFile(head.name(), head.bytes(), head.isComplete())));
    }

    /**
     * Tells whether a file is one of the engine's by its name and the start of its content: UTF-8 (a byte order mark
     * allowed), a JSON object, and for {@code seasons.json} the key {@code "seasons"}, for {@code weather.json} a first
     * member whose value is an object keyed by a season.
     *
     * <p>A game folder of another engine may hold files of the same names; they stay what they were, and a file that
     * is not UTF-8 is never claimed, since claiming it would stop the whole import when it cannot be read.
     *
     * @param name     the file's name
     * @param head     the first bytes of the file
     * @param complete whether the bytes are the whole file
     * @return {@code true} if the file is one of the engine's
     */
    static boolean looksLikeEngineFile(@NotNull final String name, @NotNull final byte[] head, final boolean complete) {
        if (!NAMES.contains(name)) {
            return false;
        }
        final String text = utf8(head, complete);
        if (text == null) {
            return false;
        }
        final String body = text.startsWith("\uFEFF") ? text.substring(1) : text;
        final String start = body.stripLeading();
        if (!start.startsWith("{")) {
            return false;
        }
        return name.equals("seasons.json") ? start.contains("\"seasons\"") : WEATHER.matcher(start).lookingAt();
    }

    /**
     * Decodes the start of a file as UTF-8, letting a character cut off at the end of an incomplete head pass.
     *
     * @param head     the bytes
     * @param complete whether they are the whole file
     * @return the text, or {@code null} if the bytes are not UTF-8
     */
    @Nullable
    private static String utf8(@NotNull final byte[] head, final boolean complete) {
        final int cut = complete ? 0 : 3;
        for (int drop = 0; drop <= Math.min(cut, head.length); drop++) {
            try {
                return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(head, 0, head.length - drop)).toString();
            } catch (final CharacterCodingException exception) {
                // A character cut off at the end of the head: try without its bytes.
            }
        }
        return null;
    }

    /**
     * Writes the file's text.
     *
     * @param content the file
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final EngineFile content) {
        return FileSet.builder().add(FILE, content.text().getBytes(StandardCharsets.UTF_8)).build();
    }

    /**
     * Tells that the format reads its files back.
     *
     * @return {@code true}
     */
    @Override
    public boolean canRead() {
        return true;
    }

    /**
     * Reads the file's text.
     *
     * @param files   the one file
     * @param current the file before
     * @return the file, or an error if it is missing or not UTF-8
     */
    @NotNull
    @Override
    public DataResult<EngineFile> read(@NotNull final FileSet files, @NotNull final EngineFile current) {
        if (!files.contains(FILE)) {
            return DataResult.error(FILE + " is missing");
        }
        try {
            return DataResult.success(new EngineFile(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(files.bytes(FILE))).toString()));
        } catch (final CharacterCodingException exception) {
            return DataResult.error(FILE + " is not UTF-8, so it could not be written back exactly");
        }
    }

    /**
     * Names the format.
     *
     * @return {@code EngineFileFormat[json]}
     */
    @NotNull
    @Override
    public String toString() {
        return "EngineFileFormat[" + NAME + "]";
    }
}
