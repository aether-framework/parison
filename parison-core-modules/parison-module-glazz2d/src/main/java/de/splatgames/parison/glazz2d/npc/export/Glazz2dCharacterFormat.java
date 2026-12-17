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

package de.splatgames.parison.glazz2d.npc.export;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.glazz2d.npc.aspect.EngineAspect;
import de.splatgames.parison.glazz2d.npc.check.RigFit;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.text.TreeText;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.appearance.Baked;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.export.ExportedPlan;
import de.splatgames.parison.npc.api.export.ExportedPlanSet;
import de.splatgames.parison.npc.api.export.ExportedPortrait;
import de.splatgames.parison.npc.api.export.ExportedRef;
import de.splatgames.parison.npc.api.export.ExportedRelation;
import de.splatgames.parison.npc.api.export.ExportedRig;
import de.splatgames.parison.npc.api.export.ExportedStop;
import de.splatgames.parison.npc.api.export.ExportedText;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exports a character the way the Glazz2D engine loads it: a folder with the character's file, its baked sprite
 * sheet and its texts.
 *
 * <ul>
 *   <li>{@code npc.json} - the character: its key as {@code id}, the string keys of its name and description, its
 *       role, homes, relations, schedule and the engine's values (walk and run speed, foot, emote anchor). Keys are
 *       written in a fixed order, so the same character gives the same bytes on every export.</li>
 *   <li>{@code npc.png} - the sheet the engine draws, baked from the character's look on export; it is never kept in
 *       the project. A character without a look has none.</li>
 *   <li>{@code lang/<locale>.json} - the texts of each language in the engine's string-table shape,
 *       {@code {"format": 1, "locale": "ja", "strings": {"<key>": "<text>"}}}, ready to merge into the game's
 *       tables.</li>
 * </ul>
 *
 * <p>The engine draws characters on 48 × 48 frames. When the character's look, or one of its variants, uses a rig of
 * another size, the export is refused before a single file is made, with a reason that names the character and the
 * rig's size and points to the readable character sheet instead. The rigs and their sizes come with the character,
 * so {@link #refusal(ExportedCharacter)} answers before the export starts and every write refuses the same way.
 *
 * <p>A game must never receive an invisible character. When the sheet cannot be drawn whole - a part file of the look
 * cannot be read as an image, the look's rig is gone or the sheet is too large to draw - the write is refused with a
 * reason that names the character and the files, and points to the character sheet, instead of writing a sheet with
 * parts left out.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class Glazz2dCharacterFormat implements ViewFormat<ExportedCharacter> {

    /**
     * The format's name.
     */
    public static final String NAME = "glazz2d";

    /**
     * The name of the character sheet format the refusal points to.
     */
    static final String SHEET = "sheet";

    /**
     * The character's file.
     */
    static final String CHARACTER = "npc.json";

    /**
     * The baked sheet's file.
     */
    static final String IMAGE = "npc.png";

    /**
     * The most unreadable files a refusal names; it counts the others.
     */
    static final int MAX_NAMED_FILES = 2;

    /**
     * The most characters of a file's name a refusal shows.
     */
    static final int MAX_FILE_NAME = 40;

    /**
     * The version of the engine's files the export writes.
     */
    private static final int FORMAT = 1;

    /**
     * Makes nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Creates the format.
     */
    public Glazz2dCharacterFormat() {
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
     * Returns the name people see.
     *
     * @return the English name
     */
    @NotNull
    @Override
    public String displayName() {
        return "Glazz2D character";
    }

    /**
     * Returns the name people see in other languages.
     *
     * @return the German and Japanese names
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Glazz2D-Figur", "ja", "Glazz2D キャラクター");
    }

    /**
     * Returns what the format makes.
     *
     * @return the English description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("A folder the Glazz2D engine loads: npc.json, the baked npc.png and the texts per language");
    }

    /**
     * Returns what the format makes, in other languages.
     *
     * @return the German and Japanese descriptions
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Ein Ordner, den die Glazz2D-Engine lädt: npc.json, das gebackene npc.png und die Texte "
                        + "je Sprache",
                "ja", "Glazz2D エンジンが読み込むフォルダー: npc.json、焼き込んだ npc.png、言語ごとのテキスト");
    }

    /**
     * Refuses a character drawn on a rig whose frames the engine cannot draw.
     *
     * @param content the character
     * @return the refusal for the first rig of the look or its variants that is not 48 × 48, pointing to the
     *         character sheet; empty if every rig fits or the character has no look
     * @throws NullPointerException if {@code content} is {@code null}
     */
    @NotNull
    @Override
    public Optional<FormatRefusal> refusal(@NotNull final ExportedCharacter content) {
        Objects.requireNonNull(content, "content");
        for (final ExportedRig rig : content.sheet().rigs()) {
            if (rig.frameWidth() != RigFit.FRAME_WIDTH || rig.frameHeight() != RigFit.FRAME_HEIGHT) {
                return Optional.of(refusal(displayName(content), rig.frameWidth(), rig.frameHeight()));
            }
        }
        return Optional.empty();
    }

    /**
     * Writes a character without an export context.
     *
     * @param content the character
     * @return the files
     * @throws NullPointerException   if {@code content} is {@code null}
     * @throws FormatRefusedException if a rig of the character is not 48 × 48; no file has been made
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedCharacter content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes a character, refusing it when a rig it is drawn on has frames the engine cannot draw.
     *
     * @param content the character
     * @param context the export's context, with the project's rigs and assets
     * @return the files
     * @throws NullPointerException    if an argument is {@code null}
     * @throws FormatRefusedException  if a rig of the character is not 48 × 48, or its sheet cannot be drawn whole: a
     *                                 part file cannot be read, the look's rig is gone or the sheet is too large; no
     *                                 file has been made
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final ExportedCharacter content, @NotNull final FormatContext context) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(context, "context");
        final Optional<FormatRefusal> refusal = this.refusal(content);
        if (refusal.isPresent()) {
            throw new FormatRefusedException(refusal.get());
        }
        final Optional<Baked> baked = baked(content, context);
        final FileSet.Builder files = FileSet.builder();
        files.text(CHARACTER, TreeText.json(character(content, baked.isPresent(), context)));
        baked.ifPresent(sheet -> files.add(IMAGE, sheet.png()));
        for (final Map.Entry<String, Map<String, String>> table : strings(content).entrySet()) {
            final ObjectNode file = NODES.objectNode();
            file.put("format", FORMAT);
            file.put("locale", table.getKey());
            final ObjectNode strings = file.putObject("strings");
            table.getValue().forEach(strings::put);
            files.text("lang/" + table.getKey() + ".json", TreeText.json(file));
        }
        return files.build();
    }

    /**
     * Bakes the character's sheet, refusing the character when the sheet cannot be drawn whole.
     *
     * @param content the character
     * @param context the export's context, which names the files that cannot be read
     * @return the sheet, or empty if the character has no look
     * @throws FormatRefusedException if the look's rig is gone, the sheet is too large to draw or a part file cannot
     *                                be read as an image
     */
    @NotNull
    private static Optional<Baked> baked(@NotNull final ExportedCharacter content,
                                         @NotNull final FormatContext context) {
        final Optional<Baked> baked;
        try {
            baked = content.sheet().bake();
        } catch (final IllegalArgumentException tooLarge) {
            throw new FormatRefusedException(undrawable(displayName(content), "its sprite sheet is too large to draw",
                    "sein Spritesheet ist zu groß zum Zeichnen", "スプライトシートが大きすぎて描けません"));
        }
        if (content.sheet().present() && baked.isEmpty()) {
            throw new FormatRefusedException(undrawable(displayName(content), "the rig of its look is gone",
                    "das Rig seines Aussehens fehlt", "見た目のリグがありません"));
        }
        if (baked.isPresent() && !baked.get().missing().isEmpty()) {
            final String files = fileNames(baked.get().missing(), context);
            throw new FormatRefusedException(undrawable(displayName(content),
                    "the part files " + files + " cannot be read as images",
                    "die Teildateien " + files + " lassen sich nicht als Bilder lesen",
                    "パーツのファイル " + files + " を画像として読めません"));
        }
        return baked;
    }

    /**
     * Words the refusal of a sheet that cannot be drawn whole.
     *
     * @param character the character's name
     * @param why       why, in English
     * @param whyDe     why, in German
     * @param whyJa     why, in Japanese
     * @return the refusal, pointing to the character sheet
     */
    @NotNull
    static FormatRefusal undrawable(@NotNull final String character,
                                    @NotNull final String why,
                                    @NotNull final String whyDe,
                                    @NotNull final String whyJa) {
        return FormatRefusal.of(fit("Glazz2D cannot draw " + character + ": " + why
                        + ". Fix the look or export the character sheet"),
                Map.of("de", fit("Glazz2D kann " + character + " nicht zeichnen: " + whyDe
                                + ". Korrigiere das Aussehen oder exportiere den Charakterbogen"),
                        "ja", fit("Glazz2D は " + character + " を描けません。" + whyJa
                                + "。見た目を直すか、キャラクターシートを書き出してください")))
                .instead(SHEET);
    }

    /**
     * Shortens a reason to the length a refusal may have, ending it with an ellipsis when it is cut.
     *
     * @param text the reason
     * @return the reason, at most {@link LocalizedText#MAX_LENGTH} characters long
     */
    @NotNull
    static String fit(@NotNull final String text) {
        return text.length() <= LocalizedText.MAX_LENGTH ? text
                : text.substring(0, LocalizedText.MAX_LENGTH - 1) + "…";
    }

    /**
     * Names files for people: each file's name in quotes, cut after {@value #MAX_FILE_NAME} characters, a file the
     * export does not know by its id, at most {@value #MAX_NAMED_FILES} of them and then how many more.
     *
     * @param files   the files
     * @param context the export's context
     * @return the names, separated by commas
     */
    @NotNull
    static String fileNames(@NotNull final List<AssetRef> files, @NotNull final FormatContext context) {
        final List<String> names = new ArrayList<>();
        for (final AssetRef file : files.subList(0, Math.min(files.size(), MAX_NAMED_FILES))) {
            final String name = context.assets().info(file).map(AssetInfo::name).orElse(file.asset().toString());
            names.add("\"" + (name.length() <= MAX_FILE_NAME ? name : name.substring(0, MAX_FILE_NAME - 1) + "…")
                    + "\"");
        }
        final String listed = String.join(", ", names);
        return files.size() > MAX_NAMED_FILES ? listed + " (+" + (files.size() - MAX_NAMED_FILES) + ")" : listed;
    }

    /**
     * Words the refusal of a rig of the wrong size.
     *
     * @param character the character's name
     * @param width     the rig's frame width
     * @param height    the rig's frame height
     * @return the refusal, pointing to the character sheet
     */
    @NotNull
    static FormatRefusal refusal(@NotNull final String character, final int width, final int height) {
        final String need = RigFit.FRAME_WIDTH + "x" + RigFit.FRAME_HEIGHT;
        final String has = width + "x" + height;
        return FormatRefusal.of("Glazz2D needs a " + need + " rig; " + character + " uses " + has
                        + ". Export the readable character sheet instead or change the rig",
                Map.of("de", "Glazz2D braucht ein " + need + "-Rig; " + character + " nutzt " + has
                                + ". Exportiere stattdessen den lesbaren Charakterbogen oder ändere das Rig",
                        "ja", "Glazz2D には " + need + " のリグが必要です。" + character + " は " + has
                                + " を使っています。代わりに読みやすいキャラクターシートを書き出すか、リグを変えてください"))
                .instead(SHEET);
    }

    /**
     * Names the character for people: its name in its source language, else in any language, else its document's
     * name, on one line.
     *
     * @param content the character
     * @return the name
     */
    @NotNull
    static String displayName(@NotNull final ExportedCharacter content) {
        final Optional<String> text = content.name().flatMap(name -> name.sourceLocale()
                .map(name.texts()::get).or(() -> name.texts().values().stream().sorted().findFirst()));
        final String name = text.filter(value -> !value.isBlank()).orElse(content.documentName());
        final String line = name.strip().lines().findFirst().orElse("");
        return line.length() <= 80 ? line : line.substring(0, 79) + "…";
    }

    /**
     * Builds the character's file.
     *
     * @param content the character
     * @param image   whether the export holds a baked sheet
     * @param context the export's context, for the portraits' paths
     * @return the file's tree
     */
    @NotNull
    private static ObjectNode character(@NotNull final ExportedCharacter content, final boolean image,
                                        @NotNull final FormatContext context) {
        final ObjectNode file = NODES.objectNode();
        file.put("format", FORMAT);
        file.put("id", content.key());
        content.name().ifPresent(text -> file.put("name", key(text)));
        content.description().ifPresent(text -> file.put("description", key(text)));
        content.role().ifPresent(role -> file.put("role", role));
        if (!content.homes().isEmpty()) {
            final ArrayNode homes = file.putArray("homes");
            for (final Home home : content.homes()) {
                final ObjectNode node = homes.addObject();
                node.put("id", home.id());
                node.set("when", encode(Condition.CODEC, home.when()));
                node.set("at", encode(LocationRef.CODEC, home.at()));
            }
        }
        if (image) {
            file.putObject("appearance").put("sheet", IMAGE);
        }
        if (!content.portraits().isEmpty()) {
            final ObjectNode portraits = NODES.objectNode();
            for (final ExportedPortrait portrait : content.portraits()) {
                context.assets().relativePath(portrait.image())
                        .ifPresent(path -> portraits.put(ref(portrait.expression()), path));
            }
            if (!portraits.isEmpty()) {
                file.set("portraits", portraits);
            }
        }
        if (!content.relations().isEmpty()) {
            final ArrayNode relations = file.putArray("relations");
            for (final ExportedRelation relation : content.relations()) {
                final ObjectNode node = relations.addObject();
                node.put("with", ref(relation.other()));
                node.put("kind", relation.kind());
                node.put("relation", relation.relation());
            }
        }
        if (!content.schedule().isEmpty()) {
            file.set("schedule", schedule(content));
        }
        final EngineAspect.Values engine = EngineAspect.of(content.aspects());
        file.put("walk_speed", content.walkSpeed().orElse(engine.walkSpeed()));
        file.put("run_speed", engine.runSpeed());
        file.putArray("foot").add(engine.footWidth()).add(engine.footHeight());
        if (engine.emoteX().isPresent() && engine.emoteY().isPresent()) {
            file.putArray("emote").add(engine.emoteX().getAsInt()).add(engine.emoteY().getAsInt());
        }
        return file;
    }

    /**
     * Builds the schedule: its plan sets with their plans and stops.
     *
     * @param content the character
     * @return the schedule's tree
     */
    @NotNull
    private static ArrayNode schedule(@NotNull final ExportedCharacter content) {
        final ArrayNode sets = NODES.arrayNode();
        for (final ExportedPlanSet set : content.schedule()) {
            final ObjectNode setNode = sets.addObject();
            setNode.put("id", set.id());
            setNode.put("name", set.name());
            setNode.set("when", encode(Condition.CODEC, set.when()));
            setNode.put("on_no_plan", set.onNoPlan().name().toLowerCase(Locale.ROOT));
            final ArrayNode plans = setNode.putArray("plans");
            for (final ExportedPlan plan : set.plans()) {
                final ObjectNode planNode = plans.addObject();
                planNode.put("id", plan.id());
                planNode.put("name", plan.name());
                planNode.set("when", encode(Condition.CODEC, plan.when()));
                final ArrayNode stops = planNode.putArray("stops");
                for (final ExportedStop stop : plan.stops()) {
                    final ObjectNode stopNode = stops.addObject();
                    stopNode.put("id", stop.id());
                    stopNode.set("at", encode(LocationRef.CODEC, stop.at()));
                    stopNode.set("time", encode(StopTime.CODEC, stop.time()));
                    stop.facing().ifPresent(facing -> stopNode.put("facing",
                            facing.name().toLowerCase(Locale.ROOT)));
                    stop.activity().ifPresent(activity -> stopNode.put("activity", ref(activity)));
                }
            }
        }
        return sets;
    }

    /**
     * Gathers the texts of the character by language, each language's keys sorted.
     *
     * @param content the character
     * @return the texts by language, by key
     */
    @NotNull
    private static Map<String, Map<String, String>> strings(@NotNull final ExportedCharacter content) {
        final Map<String, Map<String, String>> tables = new TreeMap<>();
        for (final Optional<ExportedText> text : List.of(content.name(), content.description())) {
            text.ifPresent(present -> present.texts().forEach((locale, value) ->
                    tables.computeIfAbsent(locale, ignored -> new TreeMap<>()).put(key(present), value)));
        }
        return tables;
    }

    /**
     * Returns a text's string key: its own key, else its table and entry.
     *
     * @param text the text
     * @return the key
     */
    @NotNull
    private static String key(@NotNull final ExportedText text) {
        return text.key().orElse(text.table() + "." + text.entry());
    }

    /**
     * Returns how the engine names another document: by its key, else by its id.
     *
     * @param ref the reference
     * @return the name
     */
    @NotNull
    private static String ref(@NotNull final ExportedRef ref) {
        return ref.key().orElse(ref.id());
    }

    /**
     * Encodes a value with its codec.
     *
     * @param codec the codec
     * @param value the value
     * @param <A>   the value's type
     * @return the encoded tree
     * @throws IllegalStateException if the codec cannot encode the value
     */
    @NotNull
    private static <A> JsonNode encode(@NotNull final Codec<A> codec, @NotNull final A value) {
        return codec.encodeStart(JsonNodeOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalStateException("Cannot encode " + value));
    }

    /**
     * Names the format.
     *
     * @return {@code Glazz2dCharacterFormat}
     */
    @NotNull
    @Override
    public String toString() {
        return "Glazz2dCharacterFormat";
    }
}
