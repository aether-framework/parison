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

package de.splatgames.parison.npc.format;

import de.splatgames.parison.map.api.Location;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Baked;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.Home;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.export.ExportedCredit;
import de.splatgames.parison.npc.api.export.ExportedPlan;
import de.splatgames.parison.npc.api.export.ExportedPlanSet;
import de.splatgames.parison.npc.api.export.ExportedPortrait;
import de.splatgames.parison.npc.api.export.ExportedRef;
import de.splatgames.parison.npc.api.export.ExportedRelation;
import de.splatgames.parison.npc.api.export.ExportedStop;
import de.splatgames.parison.npc.api.export.ExportedText;
import de.splatgames.parison.npc.api.schedule.StopTime;
import de.splatgames.parison.npc.api.social.GiftPreference;
import de.splatgames.parison.npc.api.social.Social;
import de.splatgames.parison.npc.service.CharacterService;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * A readable sheet of a character: one HTML file to open in a browser, print or hand to someone outside the project.
 *
 * <p>The sheet shows the character's {@linkplain CharacterExport export view}, so it shows exactly what the other
 * exports carry and nothing more: team fields the cast keeps inside the project stay out of it. Images are inline
 * {@code data:} addresses, so the file needs nothing next to it, and the page forbids everything but those images and
 * its own style, so a sheet that someone filled with markup or script still only shows text.
 *
 * <p>The sheet is written in English and cannot be read back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CharacterSheetFormat implements DocumentFormat<CharacterContent> {

    /**
     * The sheet's file.
     */
    static final String PATH = "character.html";

    /**
     * The page's content policy: nothing loads or runs but inline images and the page's own style.
     */
    static final String POLICY = "default-src 'none'; img-src data:; style-src 'unsafe-inline'";

    /**
     * The page's style.
     */
    private static final String STYLE = """
            body { margin: 0; background: #f6f5f3; color: #1d1c1a; font: 16px/1.5 system-ui, sans-serif; }
            main { max-width: 52rem; margin: 0 auto; padding: 2rem 1.5rem 3rem; }
            header { border-bottom: 1px solid #d8d5cf; margin-bottom: 1.5rem; }
            h1 { font-size: 2.25rem; margin: 0 0 .25rem; }
            h2 { font-size: 1.25rem; margin: 2rem 0 .5rem; }
            h3 { font-size: 1rem; margin: 1rem 0 .25rem; }
            dl { display: grid; grid-template-columns: max-content 1fr; gap: .25rem 1rem; }
            dt { color: #6b665e; }
            dd { margin: 0; min-width: 0; overflow-wrap: anywhere; }
            figure { display: inline-block; margin: 0 1rem 1rem 0; vertical-align: top; }
            img { image-rendering: pixelated; max-width: 100%; background: #e9e6e1; }
            figcaption, small { color: #6b665e; font-size: .875rem; }
            table { border-collapse: collapse; width: 100%; table-layout: fixed; }
            th, td { text-align: left; padding: .25rem .5rem; border-bottom: 1px solid #e3e0da; vertical-align: top;
                     overflow-wrap: anywhere; }
            h1, h2, h3, p, li, figcaption { overflow-wrap: anywhere; }
            code { font-family: ui-monospace, monospace; font-size: .875rem; }
            @media print { body { background: none; } }
            """;

    /**
     * Creates the format.
     */
    public CharacterSheetFormat() {
    }

    /**
     * Returns the name the format is chosen by in exports and imports.
     *
     * @return {@code sheet}
     */
    @NotNull
    @Override
    public String name() {
        return "sheet";
    }

    /**
     * Returns the name people see for the format.
     *
     * @return {@code Character sheet}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Character sheet";
    }

    /**
     * Returns the translations of the display name, by language.
     *
     * @return the German display name
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Charakterbogen");
    }

    /**
     * Returns a short explanation of what the format writes.
     *
     * @return what the file is for
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("A readable page about the character, with its images, to open, print or pass on.");
    }

    /**
     * Returns the translations of the description, by language.
     *
     * @return the German description
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of("de", "Eine lesbare Seite über den Charakter mit seinen Bildern, zum Öffnen, Drucken oder "
                + "Weitergeben.");
    }

    /**
     * Writes the content as files.
     *
     * <p>Without a context the sheet shows only what the content itself holds, by id.
     *
     * @param content the content
     * @return the file {@code character.html}
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final CharacterContent content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes the content as files.
     *
     * <p>Homes and stops are named by their object and map when the project's maps answer, and by the object's id
     * without them.
     *
     * @param content the content
     * @param context the export's project, services and files
     * @return the file {@code character.html}
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final CharacterContent content, @NotNull final FormatContext context) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(context, "context");
        final ExportedCharacter character = CharacterExport.map(document(content, context), context);
        final Map<String, String> labels = new HashMap<>();
        for (final Field field : CharacterService.cast(context.project()).fields().resolved()) {
            labels.putIfAbsent(field.id(), field.label().text());
        }
        final Optional<Maps> maps = context.services().find(MapApi.MAPS);
        final Page page = new Page(ref -> maps.map(found -> place(found, ref))
                .orElseGet(() -> "<code>" + Html.text(ref.object()) + "</code>"),
                file -> context.assets().info(file).map(AssetInfo::name).orElse(file.asset().toString()));
        page.render(character, labels, ref -> Images.inline(context, ref.image()));
        return FileSet.builder().text(PATH, page.toString()).build();
    }

    /**
     * Describes the files the format writes.
     *
     * @return the single file
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(PATH);
    }

    /**
     * Finds the document the content belongs to among the project's characters.
     *
     * @param content the content
     * @param context the export's context
     * @return the project's document with the same content, else one with the same key, else a document of its own
     *         under a new id
     */
    @NotNull
    private static ProjectDocument<CharacterContent> document(@NotNull final CharacterContent content,
                                                              @NotNull final FormatContext context) {
        ProjectDocument<CharacterContent> sameKey = null;
        for (final ProjectDocument<CharacterContent> each : context.project().documents(NpcApi.CHARACTER)) {
            if (each.content().equals(content)) {
                return each;
            }
            if (sameKey == null && each.content().key().equals(content.key())) {
                sameKey = each;
            }
        }
        if (sameKey != null) {
            return new ProjectDocument<>(NpcApi.CHARACTER, sameKey.id(), sameKey.name(), content);
        }
        return new ProjectDocument<>(NpcApi.CHARACTER, StableIds.next(), content.key(), content);
    }

    /**
     * The page being written.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Page {

        /**
         * The page so far.
         */
        @NotNull
        private final StringBuilder html = new StringBuilder(8192);

        /**
         * Names a place as escaped HTML.
         */
        @NotNull
        private final Function<LocationRef, String> places;

        /**
         * Names a file for people, unescaped.
         */
        @NotNull
        private final Function<AssetRef, String> files;

        /**
         * Creates an empty page.
         *
         * @param places names a place as escaped HTML
         * @param files  names a file for people, unescaped
         */
        Page(@NotNull final Function<LocationRef, String> places, @NotNull final Function<AssetRef, String> files) {
            this.places = places;
            this.files = files;
        }

        /**
         * Writes the whole page.
         *
         * @param character the character's view
         * @param labels    the team fields' labels by id
         * @param images    returns a portrait as an inline address
         */
        void render(@NotNull final ExportedCharacter character,
                    @NotNull final Map<String, String> labels,
                    @NotNull final Function<ExportedPortrait, Optional<String>> images) {
            final String title = character.name().flatMap(CharacterSheetFormat::shown)
                    .orElse(character.documentName().isEmpty() ? character.key() : character.documentName());
            this.line("<!DOCTYPE html>");
            this.line("<html lang=\"en\">");
            this.line("<head>");
            this.line("<meta charset=\"utf-8\">");
            this.line("<meta http-equiv=\"Content-Security-Policy\" content=\"" + POLICY + "\">");
            this.line("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
            this.line("<title>" + Html.text(title) + "</title>");
            this.html.append("<style>\n").append(STYLE).append("</style>\n");
            this.line("</head>");
            this.line("<body>");
            this.line("<main>");
            this.line("<header>");
            this.line("<h1>" + Html.text(title) + "</h1>");
            character.roleName().or(character::role)
                    .ifPresent(role -> this.line("<p>" + Html.text(role) + "</p>"));
            this.line("</header>");
            this.about(character);
            this.look(character, images);
            this.homes(character.homes());
            this.schedule(character.schedule());
            this.relations(character.relations());
            character.social().ifPresent(this::social);
            this.fields(character.fields(), labels);
            this.credits(character.credits());
            this.line("<footer><small>Exported from Parison</small></footer>");
            this.line("</main>");
            this.line("</body>");
            this.line("</html>");
        }

        /**
         * Writes the character's identity and description.
         *
         * @param character the character's view
         */
        private void about(@NotNull final ExportedCharacter character) {
            this.line("<section>");
            this.line("<h2>About</h2>");
            this.line("<dl>");
            this.entry("Key", "<code>" + Html.text(character.key()) + "</code>");
            if (!character.formerKeys().isEmpty()) {
                this.entry("Former keys", character.formerKeys().stream()
                        .map(key -> "<code>" + Html.text(key) + "</code>").collect(Collectors.joining(", ")));
            }
            character.archetype().ifPresent(archetype -> this.entry("Archetype", Html.text(named(archetype))));
            character.role().ifPresent(role -> this.entry("Role", Html.text(character.roleName().orElse(role))));
            character.walkSpeed().ifPresent(speed -> this.entry("Walk speed", Html.text(speed + " tiles per second")));
            character.description().ifPresent(text -> this.entry("Description", Html.text(shown(text)
                    .orElse(text.key().orElse(text.entry())))));
            this.line("</dl>");
            this.line("</section>");
        }

        /**
         * Writes the baked sprite sheet and the portraits, and says so in the page when the sprite sheet cannot be
         * drawn whole: a part file that cannot be read, a rig that is gone or a sheet too large to draw.
         *
         * @param character the character's view
         * @param images    returns a portrait as an inline address
         */
        private void look(@NotNull final ExportedCharacter character,
                          @NotNull final Function<ExportedPortrait, Optional<String>> images) {
            Optional<Baked> baked;
            String unreadable = null;
            try {
                baked = character.sheet().bake();
            } catch (final IllegalArgumentException tooLarge) {
                baked = Optional.empty();
                unreadable = "The sprite sheet is too large to draw.";
            }
            if (character.sheet().present() && baked.isEmpty() && unreadable == null) {
                unreadable = "The sprite sheet cannot be drawn: the rig of the look is gone.";
            }
            final StringBuilder figures = new StringBuilder();
            baked.ifPresent(sheet -> figures.append("<figure><img src=\"")
                    .append(Images.address("image/png", sheet.png()))
                    .append("\" alt=\"Sprite sheet\"><figcaption>Sprite sheet</figcaption></figure>\n"));
            if (baked.isPresent() && !baked.get().missing().isEmpty()) {
                unreadable = "These part files cannot be read as images and are missing from the sprite sheet: "
                        + baked.get().missing().stream().map(this.files).collect(Collectors.joining(", ")) + ".";
            }
            if (unreadable != null) {
                figures.append("<p role=\"alert\"><strong>").append(Html.text(unreadable))
                        .append("</strong></p>\n");
            }
            for (final ExportedPortrait portrait : character.portraits()) {
                final String name = Html.text(named(portrait.expression()));
                images.apply(portrait).ifPresent(address -> figures.append("<figure><img src=\"").append(address)
                        .append("\" alt=\"").append(name).append("\"><figcaption>").append(name)
                        .append("</figcaption></figure>\n"));
            }
            if (!figures.isEmpty()) {
                this.line("<section>");
                this.line("<h2>Look</h2>");
                this.html.append(figures);
                this.line("</section>");
            }
        }

        /**
         * Writes where the character lives.
         *
         * @param homes the homes
         */
        private void homes(@NotNull final List<Home> homes) {
            if (homes.isEmpty()) {
                return;
            }
            this.line("<section>");
            this.line("<h2>Homes</h2>");
            this.line("<ul>");
            for (final Home home : homes) {
                this.line("<li>" + this.places.apply(home.at()) + "</li>");
            }
            this.line("</ul>");
            this.line("</section>");
        }

        /**
         * Writes the schedule, plan by plan.
         *
         * @param schedule the plan sets
         */
        private void schedule(@NotNull final List<ExportedPlanSet> schedule) {
            if (schedule.isEmpty()) {
                return;
            }
            this.line("<section>");
            this.line("<h2>Schedule</h2>");
            for (final ExportedPlanSet set : schedule) {
                for (final ExportedPlan plan : set.plans()) {
                    this.line("<h3>" + Html.text(set.name()) + ": " + Html.text(plan.name()) + "</h3>");
                    if (plan.broken().isPresent()) {
                        this.line("<p>This plan reuses a plan that cannot be followed.</p>");
                    }
                    if (plan.stops().isEmpty()) {
                        continue;
                    }
                    this.line("<table>");
                    this.line("<thead><tr><th>Time</th><th>Place</th><th>Facing</th><th>Activity</th></tr></thead>");
                    this.line("<tbody>");
                    for (final ExportedStop stop : plan.stops()) {
                        this.line("<tr><td>" + time(stop.time()) + "</td><td>" + this.places.apply(stop.at())
                                + "</td><td>"
                                + stop.facing().map(facing -> facing.name().toLowerCase(Locale.ROOT)).orElse("")
                                + "</td><td>"
                                + stop.activity().map(activity -> Html.text(named(activity))).orElse("")
                                + "</td></tr>");
                    }
                    this.line("</tbody>");
                    this.line("</table>");
                }
            }
            this.line("</section>");
        }

        /**
         * Writes the character's relations.
         *
         * @param relations the relations
         */
        private void relations(@NotNull final List<ExportedRelation> relations) {
            if (relations.isEmpty()) {
                return;
            }
            this.line("<section>");
            this.line("<h2>Relations</h2>");
            this.line("<ul>");
            for (final ExportedRelation relation : relations) {
                this.line("<li>" + Html.text(relation.kindName().orElse(relation.kind())) + ": "
                        + Html.text(named(relation.other()))
                        + (relation.note().isEmpty() ? "" : " <small>" + Html.text(relation.note()) + "</small>")
                        + "</li>");
            }
            this.line("</ul>");
            this.line("</section>");
        }

        /**
         * Writes the social details.
         *
         * @param social the details
         */
        private void social(@NotNull final Social social) {
            this.line("<section>");
            this.line("<h2>Social</h2>");
            this.line("<dl>");
            social.birthday().ifPresent(birthday -> this.entry("Birthday",
                    Html.text(birthday.period() + " " + birthday.day())));
            this.entry("Romanceable", social.romanceable() ? "yes" : "no");
            for (final GiftPreference gift : social.gifts()) {
                this.entry("Gift", "<code>" + Html.text(gift.item()) + "</code> "
                        + gift.reaction().name().toLowerCase(Locale.ROOT));
            }
            this.line("</dl>");
            this.line("</section>");
        }

        /**
         * Writes the team fields.
         *
         * @param fields the fields the view carries
         * @param labels the fields' labels by id
         */
        private void fields(@NotNull final Map<String, JsonNode> fields, @NotNull final Map<String, String> labels) {
            if (fields.isEmpty()) {
                return;
            }
            this.line("<section>");
            this.line("<h2>Details</h2>");
            this.line("<dl>");
            fields.forEach((id, value) -> this.entry(Html.text(labels.getOrDefault(id, id)),
                    value.isString() ? Html.text(value.stringValue()) : "<code>" + Html.text(value.toString())
                            + "</code>"));
            this.line("</dl>");
            this.line("</section>");
        }

        /**
         * Writes the licenses and credits of the drawn parts.
         *
         * @param credits the credits
         */
        private void credits(@NotNull final List<ExportedCredit> credits) {
            if (credits.isEmpty()) {
                return;
            }
            this.line("<section>");
            this.line("<h2>Credits</h2>");
            this.line("<table>");
            this.line("<thead><tr><th>Part</th><th>Rig</th><th>License</th><th>Credits</th></tr></thead>");
            this.line("<tbody>");
            for (final ExportedCredit credit : credits) {
                this.line("<tr><td>" + Html.text(credit.name()) + "</td><td>" + Html.text(named(credit.rig()))
                        + "</td><td>" + Html.text(credit.license().orElse("")) + "</td><td>"
                        + Html.text(credit.credits().orElse("")) + "</td></tr>");
            }
            this.line("</tbody>");
            this.line("</table>");
            this.line("</section>");
        }

        /**
         * Writes a term and its description.
         *
         * @param term        the escaped term
         * @param description the escaped description
         */
        private void entry(@NotNull final String term, @NotNull final String description) {
            this.line("<dt>" + term + "</dt><dd>" + description + "</dd>");
        }

        /**
         * Writes a line.
         *
         * @param line the line, escaped
         */
        private void line(@NotNull final String line) {
            this.html.append(line).append('\n');
        }

        /**
         * Returns the page.
         *
         * @return the HTML
         */
        @NotNull
        @Override
        public String toString() {
            return this.html.toString();
        }
    }

    /**
     * Returns the text a translated text shows, in its source language.
     *
     * @param text the text
     * @return the text, or empty if the project has none for it
     */
    @NotNull
    private static Optional<String> shown(@NotNull final ExportedText text) {
        return text.sourceLocale().map(text.texts()::get).filter(shown -> !shown.isEmpty())
                .or(() -> text.texts().values().stream().filter(shown -> !shown.isEmpty()).findFirst());
    }

    /**
     * Returns what a reference is shown as.
     *
     * @param ref the reference
     * @return its name, else its key, else its id
     */
    @NotNull
    private static String named(@NotNull final ExportedRef ref) {
        return ref.name().filter(name -> !name.isEmpty()).or(ref::key).orElse(ref.id());
    }

    /**
     * Names a place by its object and its map, as the people who placed it see them.
     *
     * <p>The sheet is read by people outside the project, such as voice actors, to whom an object's id says nothing.
     *
     * @param maps the project's maps
     * @param ref  the place
     * @return the escaped HTML: {@code Market stall – Village}; for an unnamed object its cell on the map; for an
     *         object that is gone, words saying so
     */
    @NotNull
    private static String place(@NotNull final Maps maps, @NotNull final LocationRef ref) {
        final Optional<Location> location = maps.object(ref);
        if (location.isEmpty()) {
            return "A place that no longer exists";
        }
        final String object = location.get().object().name().strip();
        final String map = Html.text(location.get().mapName());
        if (object.isEmpty()) {
            return "The place at " + location.get().cell().x() + "," + location.get().cell().y() + " – " + map;
        }
        return Html.text(object) + " – " + map;
    }

    /**
     * Returns a stop's time as text.
     *
     * @param time the time
     * @return for example {@code arrive by 08:00}
     */
    @NotNull
    private static String time(@NotNull final StopTime time) {
        return switch (time) {
            case StopTime.ArriveBy arrive -> "arrive by " + clock(arrive.minute());
            case StopTime.LeaveAt leave -> "leave at " + clock(leave.minute());
        };
    }

    /**
     * Returns a minute of the day as a clock time.
     *
     * @param minute the minute of the day
     * @return {@code HH:MM}
     */
    @NotNull
    private static String clock(final int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }
}
