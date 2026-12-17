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

package de.splatgames.parison.glazz2d.font.check;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.glazz2d.font.BmFont;
import de.splatgames.parison.glazz2d.font.BmFontReader;
import de.splatgames.parison.glazz2d.font.layout.TextBox;
import de.splatgames.parison.glazz2d.font.layout.UiSettings;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.extension.CharacterCheck;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that a character's texts fit the game's dialog box in every language: the box comes from the project's UI
 * settings ({@code ui/ui.json}), the font from its BMFont files, and the texts from the character.
 *
 * <p>Each language is set in its own font when the project has one, {@code ui/font_<language>.fnt} (such as
 * {@code ui/font_ja.fnt}), and else in the font the UI settings name. A text that needs more lines than the box shows
 * is reported once per language, on the text, for example {@code ja: Mira's description needs 4 lines, the box
 * holds 3}; a text with characters its font has no glyph for is reported once per language as well. A project without
 * UI settings is not a Glazz2D game yet and gets no problem; settings or a font the check cannot read get one problem
 * that says what is wrong, never an exception.
 *
 * <p>The check holds no state between runs and is thread-safe when its sources are.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class BoxFitCheck implements CharacterCheck {

    /**
     * The code of a text that needs more lines than the box shows.
     */
    public static final String OVERFLOW = "glazz2d-text-overflow";

    /**
     * The code of a text with characters its font cannot draw.
     */
    public static final String GLYPHS = "glazz2d-glyph-missing";

    /**
     * The code of UI settings or a font the check cannot read.
     */
    public static final String UNREADABLE = "glazz2d-font-unreadable";

    /**
     * The UI settings file.
     */
    public static final String SETTINGS = "ui/ui.json";

    /**
     * The texts checked, in order.
     */
    @NotNull
    private static final List<String> TEXTS = List.of("name", "description");

    /**
     * The most missing characters a problem names.
     */
    private static final int MAX_NAMED = 12;

    /**
     * Where the files and texts come from, for the context of one run.
     */
    @NotNull
    private final Function<CheckContext, BoxFitSources> sources;

    /**
     * Creates the check.
     *
     * @param sources where the files and texts come from
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    public BoxFitCheck(@NotNull final BoxFitSources sources) {
        Objects.requireNonNull(sources, "sources");
        this.sources = context -> sources;
    }

    /**
     * Creates the check from a function that gives the sources of each run.
     *
     * @param sources gives the sources of the run whose context it gets
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    private BoxFitCheck(@NotNull final Function<CheckContext, BoxFitSources> sources) {
        this.sources = Objects.requireNonNull(sources, "sources");
    }

    /**
     * Returns the check as Parison runs it in a project: files come from the project's files every member may see
     * ({@link CheckContext#file(String)}), and a character's own name and description come in every language from
     * the Translation module's strings, when it is enabled.
     *
     * @return the check
     * @since 0.3.0
     */
    @NotNull
    public static BoxFitCheck inProject() {
        return new BoxFitCheck(ProjectSources::new);
    }

    /**
     * Checks one character.
     *
     * @param document the character
     * @param context  the check's context, which receives the problems
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void check(@NotNull final ProjectDocument<CharacterContent> document, @NotNull final CheckContext context) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(context, "context");
        final BoxFitSources sources = Objects.requireNonNull(this.sources.apply(context), "sources");
        final Optional<byte[]> settingsFile = sources.file(SETTINGS);
        if (settingsFile.isEmpty()) {
            return;
        }
        final DataResult<UiSettings> settings = UiSettings.read(SETTINGS, settingsFile.get());
        if (settings.error().isPresent() || settings.result().isEmpty()) {
            final String error = settings.error().orElse(null);
            context.report(error != null
                    ? Problem.warning(UNREADABLE, Place.of(document, DocumentPath.ROOT), error)
                    .translated("de", "Die UI-Einstellungen sind nicht lesbar: " + error)
                    .translated("ja", "UI 設定を読み取れません：" + error)
                    : Problem.warning(UNREADABLE, Place.of(document, DocumentPath.ROOT), SETTINGS + " cannot be read")
                    .translated("de", SETTINGS + " ist nicht lesbar")
                    .translated("ja", SETTINGS + " を読み取れません"));
            return;
        }
        final UiSettings ui = settings.result().get();
        final Map<String, Optional<BmFont>> fonts = new HashMap<>();
        final String who = document.name().strip().lines().findFirst().orElse(document.id());
        for (final String text : TEXTS) {
            final DocumentPath path = DocumentPath.ROOT.property("values").property(text);
            final Map<String, String> texts = new TreeMap<>(sources.texts(document, text));
            for (final Map.Entry<String, String> entry : texts.entrySet()) {
                final String language = entry.getKey();
                final Optional<BmFont> font = fonts.computeIfAbsent(language,
                        ignored -> BoxFitCheck.font(sources, ui, language, document, context));
                if (font.isEmpty()) {
                    continue;
                }
                final TextBox.Fit fit = ui.box(font.get()).fit(entry.getValue(), font.get(),
                        Locale.forLanguageTag(language));
                final Place place = Place.of(document, path);
                if (fit.overflows()) {
                    context.report(Problem.warning(OVERFLOW, place, language + ": " + who + "'s " + text
                            + " needs " + fit.needed() + " lines, the box holds " + fit.holds())
                            .translated("de", language + ": " + field(text, "de") + " von " + who + " braucht "
                                    + fit.needed() + " Zeilen, die Textbox fasst " + fit.holds())
                            .translated("ja", language + "：" + who + "の" + field(text, "ja") + "は "
                                    + fit.needed() + " 行必要ですが、テキストボックスには " + fit.holds()
                                    + " 行しか入りません"));
                }
                if (!fit.missing().isEmpty()) {
                    final List<String> named = fit.missing().subList(0, Math.min(MAX_NAMED, fit.missing().size()));
                    final String glyphs = String.join(" ", named) + (fit.missing().size() > MAX_NAMED ? " …" : "");
                    context.report(Problem.warning(GLYPHS, place, language + ": the font has no glyph for "
                            + glyphs + " in " + who + "'s " + text)
                            .translated("de", language + ": Der Schrift fehlen Zeichen für " + glyphs + " "
                                    + field(text, "de-in") + " von " + who)
                            .translated("ja", language + "：" + who + "の" + field(text, "ja") + "にある " + glyphs
                                    + " のグリフがフォントにありません"));
                }
            }
        }
    }

    /**
     * Names a checked text field in a language of the problem text.
     *
     * @param text     the field: {@code name} or {@code description}
     * @param language {@code de} for the subject of a German sentence, {@code de-in} for "in the field" in German,
     *                 or {@code ja}
     * @return the field's name, such as {@code der Name} or {@code im Namen}
     */
    @NotNull
    private static String field(@NotNull final String text, @NotNull final String language) {
        final boolean name = "name".equals(text);
        if ("ja".equals(language)) {
            return name ? "名前" : "説明";
        }
        if ("de-in".equals(language)) {
            return name ? "im Namen" : "in der Beschreibung";
        }
        return name ? "der Name" : "die Beschreibung";
    }

    /**
     * Reads the font of a language, reporting a font it cannot read.
     *
     * @param sources  where the files come from
     * @param ui       the UI settings
     * @param language the language
     * @param document the character, where a problem goes
     * @param context  the check's context
     * @return the font, or empty if there is none or it cannot be read
     */
    @NotNull
    private static Optional<BmFont> font(@NotNull final BoxFitSources sources,
                                         @NotNull final UiSettings ui,
                                         @NotNull final String language,
                                         @NotNull final ProjectDocument<CharacterContent> document,
                                         @NotNull final CheckContext context) {
        final String own = "ui/font_" + language + ".fnt";
        Optional<byte[]> bytes = language.matches("[A-Za-z0-9-]{1,35}") ? sources.file(own) : Optional.empty();
        String path = own;
        if (bytes.isEmpty()) {
            path = "ui/" + ui.font();
            bytes = sources.file(path);
        }
        if (bytes.isEmpty()) {
            context.report(Problem.warning(UNREADABLE, Place.of(document, DocumentPath.ROOT),
                    language + ": the font " + path + " is not in the project")
                    .translated("de", language + ": Die Schrift " + path + " ist nicht im Projekt")
                    .translated("ja", language + "：フォント " + path + " がプロジェクトにありません"));
            return Optional.empty();
        }
        final DataResult<BmFont> font = BmFontReader.read(path, bytes.get());
        if (font.result().isEmpty()) {
            final String error = font.error().orElse(null);
            context.report(error != null
                    ? Problem.warning(UNREADABLE, Place.of(document, DocumentPath.ROOT), language + ": " + error)
                    .translated("de", language + ": Die Schrift ist nicht lesbar: " + error)
                    .translated("ja", language + "：フォントを読み取れません：" + error)
                    : Problem.warning(UNREADABLE, Place.of(document, DocumentPath.ROOT),
                    language + ": " + path + " cannot be read")
                    .translated("de", language + ": " + path + " ist nicht lesbar")
                    .translated("ja", language + "：" + path + " を読み取れません"));
        }
        return font.result();
    }

    /**
     * Names the check.
     *
     * @return {@code BoxFitCheck}
     */
    @NotNull
    @Override
    public String toString() {
        return "BoxFitCheck";
    }
}
