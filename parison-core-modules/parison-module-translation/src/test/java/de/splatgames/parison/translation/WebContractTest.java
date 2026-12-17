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

package de.splatgames.parison.translation;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationChecks;
import de.splatgames.parison.translation.table.TranslationTable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the contract between the Java side of the module and its browser UI, which read and write the same stored
 * translation tables.
 *
 * <p>The fixtures under {@code src/test/resources/contract} are shared with the tests of the UI:
 * <ul>
 *   <li>{@code table.json} is a table with every feature of the stored form, written by this test with
 *       {@link TranslationTable#CODEC}. The UI's test reads it and writes it back unchanged. When the codec changes,
 *       the test fails until the fixture is rewritten with {@code -Dparison.contract.update=true}, so the UI's test
 *       always runs against what the server writes.</li>
 *   <li>{@code rules.json} lists keys, locales, speakers and hashes with their validity, and stored tables that break
 *       exactly one rule each, named in {@code rule}; {@code implies} lists rules that necessarily break with it, such
 *       as the source locale of a table without locales. Both sides check every case, and both check that the file
 *       covers exactly the rules they know. The Java side reports only the first problem, so it checks that one.</li>
 *   <li>{@code hashes.json} pins the text hash for both sides, including padding boundaries, astral characters,
 *       combining marks, line breaks and lone surrogates.</li>
 *   <li>{@code checks.json} pins the checks: a source text, a translation, an optional maximum length, and the
 *       findings in order with their severity.</li>
 *   <li>{@code table-v1-migrated.json} is what the fix of {@link TranslationData} makes of {@code table-v1.json};
 *       the UI's test reads it like any version 2 table.</li>
 *   <li>{@code work.json} holds the work queues of the table type, with their ids, states, activities and whether
 *       they are exclusive to them, in display order; the module's activities as the server describes them (their
 *       areas, whether they are done per language or in the source language, and their illustration) and the names
 *       of its illustrations, which the onboarding test of the UI runs on; and the work
 *       {@link TranslationWork#of(TranslationTable)} counts for {@code table.json}, in the form the server returns in
 *       a document summary. The UI's counts for the same table must agree with it. It is rewritten like
 *       {@code table.json}.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WebContractTest {

    /**
     * The system property that rewrites {@code table.json} instead of comparing it.
     */
    private static final String UPDATE_PROPERTY = "parison.contract.update";

    /**
     * The checked-in golden table, below the module's directory.
     */
    private static final Path TABLE_FIXTURE = Path.of(System.getProperty("basedir", "."))
            .resolve("src/test/resources/contract/table.json");

    /**
     * The checked-in queues and work counts of the golden table, below the module's directory.
     */
    private static final Path WORK_FIXTURE = Path.of(System.getProperty("basedir", "."))
            .resolve("src/test/resources/contract/work.json");

    /**
     * Reads and writes the fixtures.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Writes the golden table: two spaces per level, line feeds whatever the platform, {@code "name": value}.
     */
    private static final DefaultPrettyPrinter PRINTER = new DefaultPrettyPrinter(Separators.createDefaultInstance()
            .withObjectNameValueSpacing(Separators.Spacing.AFTER)
            .withObjectEmptySeparator("")
            .withArrayEmptySeparator(""))
            .withObjectIndenter(new DefaultIndenter("  ", "\n"))
            .withArrayIndenter(new DefaultIndenter("  ", "\n"));

    /**
     * What the Java side reports for each rule a stored table can break, as part of the decoding error; a malformed
     * table has several messages, so its rule only requires that decoding fails.
     */
    private static final Map<String, String> RULE_MESSAGES = Map.ofEntries(
            Map.entry("malformed", ""),
            Map.entry("noLocales", "needs at least one locale"),
            Map.entry("invalidLocale", "Invalid locale"),
            Map.entry("duplicateLocale", "is listed twice"),
            Map.entry("unknownSourceLocale", "The source locale"),
            Map.entry("invalidId", "Invalid entry id"),
            Map.entry("duplicateId", "The entry id"),
            Map.entry("invalidKey", "Invalid key"),
            Map.entry("duplicateKey", "The key"),
            Map.entry("unknownTextLocale", "which is not one of the locales"),
            Map.entry("invalidTextObject", "Invalid text object"),
            Map.entry("invalidHash", "Invalid hash"),
            Map.entry("basisOnSource", "has a basis"),
            Map.entry("invalidMaxLength", "Invalid maxLength"),
            Map.entry("invalidSpeaker", "Invalid speaker"));

    @Test
    @DisplayName("the golden table.json is what the codec writes for the maximal table, and reads back to it")
    void goldenTable() throws IOException {
        final String written = write(TranslationTable.CODEC.encodeStart(JsonNodeOps.INSTANCE, maximalTable())
                .getOrThrow(AssertionError::new));
        if (Boolean.getBoolean(UPDATE_PROPERTY)) {
            Files.createDirectories(TABLE_FIXTURE.getParent());
            Files.writeString(TABLE_FIXTURE, written, StandardCharsets.UTF_8);
        }
        final String checkedIn = Files.exists(TABLE_FIXTURE)
                ? Files.readString(TABLE_FIXTURE, StandardCharsets.UTF_8)
                : "";

        assertThat(checkedIn)
                .as("%s differs from what the codec writes; if the change is intended, rewrite it with "
                        + "mvn -pl parison-core-modules/parison-module-translation verify -D%s=true and check the "
                        + "web tests", TABLE_FIXTURE, UPDATE_PROPERTY)
                .isEqualTo(written);
        assertThat(decode(MAPPER.readTree(checkedIn)).result()).contains(maximalTable());
    }

    @Test
    @DisplayName("the golden table has every feature the stored form has")
    void goldenTableIsMaximal() {
        final TranslationTable table = maximalTable();

        assertThat(table.locales()).contains("pt-BR", "zh-Hant-TW");
        assertThat(table.unknownFields()).isNotEmpty();
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.unknownFields()).isNotEmpty());
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.contributions()).hasSize(2));
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.note()).isPresent());
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.texts()).isEmpty());
        assertThat(table.entries()).anySatisfy(entry ->
                assertThat(entry.key()).hasSize(TranslationTable.MAX_KEY_LENGTH));
        assertThat(table.entries()).anySatisfy(entry -> assertThat(entry.texts().values()).anySatisfy(text ->
                assertThat(text.text().codePointCount(0, text.text().length())).isLessThan(text.text().length())));
        assertThat(table.review()).isTrue();
        assertThat(table.entries()).anySatisfy(entry -> {
            assertThat(entry.speaker()).isPresent();
            assertThat(entry.maxLength()).isPresent();
            assertThat(entry.earlierSources()).isNotEmpty();
        });
        final List<TranslationTable.Text> texts = table.entries().stream()
                .flatMap(entry -> entry.texts().values().stream()).toList();
        assertThat(texts).anySatisfy(text -> assertThat(text.basis()).isPresent());
        assertThat(texts).anySatisfy(text -> assertThat(text.draft()).isTrue());
        assertThat(texts).anySatisfy(text -> assertThat(text.isApproved()).isTrue());
        assertThat(texts).anySatisfy(text -> assertThat(text.approved().isPresent() && !text.isApproved()).isTrue());
        assertThat(texts).anySatisfy(text -> assertThat(text.dismissed()).contains("punctuation", "futureCheck"));
        assertThat(texts).anySatisfy(text -> assertThat(text.returned()).isPresent());
        assertThat(texts).anySatisfy(text -> assertThat(text.unknownFields()).isNotEmpty());
        assertThat(table.entries().getFirst().texts().keySet().stream().map(locale ->
                table.state(table.entries().getFirst(), locale))).contains(TextState.DONE, TextState.OUTDATED,
                TextState.DRAFT, TextState.REVIEW);
    }

    @Test
    @DisplayName("the golden table has the states and the progress the UI derives from it")
    void goldenTableStates() {
        final TranslationTable table = maximalTable();
        final List<TranslationTable.Entry> entries = table.entries();

        assertThat(table.locales().stream().map(locale -> table.state(entries.get(0), locale))).containsExactly(
                TextState.DONE, TextState.DONE, TextState.DRAFT, TextState.REVIEW, TextState.OUTDATED);
        assertThat(table.locales().stream().map(locale -> table.state(entries.get(1), locale))).containsExactly(
                TextState.DONE, TextState.MISSING, TextState.REVIEW, TextState.MISSING, TextState.MISSING);
        assertThat(table.locales().stream().map(locale -> table.state(entries.get(2), locale)))
                .containsOnly(TextState.MISSING);
        assertThat(table.locales().stream().map(locale -> table.state(entries.get(3), locale))).containsExactly(
                TextState.MISSING, TextState.PROBLEM, TextState.MISSING, TextState.MISSING, TextState.PROBLEM);
        assertThat(table.progress()).containsExactly(
                ProgressFacet.language("de", Map.of(ProgressState.MISSING, 2, ProgressState.PROBLEM, 1,
                        ProgressState.DONE, 1)),
                ProgressFacet.language("ja", Map.of(ProgressState.MISSING, 2, ProgressState.IN_PROGRESS, 2)),
                ProgressFacet.language("pt-BR", Map.of(ProgressState.MISSING, 3, ProgressState.IN_PROGRESS, 1)),
                ProgressFacet.language("zh-Hant-TW", Map.of(ProgressState.MISSING, 2, ProgressState.ATTENTION, 1,
                        ProgressState.PROBLEM, 1)));
    }

    @Test
    @DisplayName("the golden work.json holds the declared queues, activities and illustrations, and the work counted "
            + "for the golden table")
    void goldenWork() throws IOException {
        final ObjectNode root = MAPPER.createObjectNode();
        final ArrayNode queues = root.putArray("queues");
        for (final WorkQueue queue : TranslationWork.QUEUES) {
            final ObjectNode node = queues.addObject();
            node.put("id", queue.id());
            node.put("state", queue.state().name());
            final ArrayNode activities = node.putArray("activities");
            queue.activities().forEach(activities::add);
            if (queue.exclusive()) {
                node.put("exclusive", true);
            }
        }
        final ModuleDefinition module = ModuleDefinition.of(new TranslationModule());
        final ArrayNode activities = root.putArray("activities");
        for (final ActivityDefinition activity : module.activities()) {
            final ObjectNode node = activities.addObject();
            node.put("id", activity.id());
            final ArrayNode areas = node.putArray("areas");
            activity.areas().forEach(area -> areas.add(area.name()));
            node.put("perLanguage", activity.perLanguage());
            node.put("inSourceLanguage", activity.inSourceLanguage());
            activity.illustration().ifPresent(illustration -> node.put("illustration", illustration));
            activity.demo().ifPresent(demo -> node.put("demo", demo));
        }
        final ArrayNode illustrations = root.putArray("illustrations");
        module.illustrations().forEach(illustration -> illustrations.add(illustration.name()));
        final ArrayNode work = root.putArray("work");
        for (final WorkCount count : TranslationWork.of(maximalTable())) {
            final ObjectNode node = work.addObject();
            node.put("queue", count.queue());
            count.scope().ifPresent(scope -> node.putObject("scope").put("kind", scope.kind().name())
                    .put("id", scope.id()));
            node.put("count", count.count());
        }
        final String written = write(root);
        if (Boolean.getBoolean(UPDATE_PROPERTY)) {
            Files.createDirectories(WORK_FIXTURE.getParent());
            Files.writeString(WORK_FIXTURE, written, StandardCharsets.UTF_8);
        }
        final String checkedIn = Files.exists(WORK_FIXTURE)
                ? Files.readString(WORK_FIXTURE, StandardCharsets.UTF_8)
                : "";

        assertThat(checkedIn)
                .as("%s differs from the declared queues and the work counted for the golden table; if the change "
                        + "is intended, rewrite it with mvn -pl parison-core-modules/parison-module-translation "
                        + "verify -D%s=true and check the web tests", WORK_FIXTURE, UPDATE_PROPERTY)
                .isEqualTo(written);
    }

    @Test
    @DisplayName("the golden table has work in every target queue and in the developer's queues")
    void goldenTableWork() {
        final TranslationTable table = maximalTable();

        assertThat(TranslationWork.of(table)).containsExactly(
                WorkCount.of("to-translate", WorkScope.language("de"), 2),
                WorkCount.of("problems", WorkScope.language("de"), 1),
                WorkCount.of("to-translate", WorkScope.language("ja"), 3),
                WorkCount.of("needs-review", WorkScope.language("ja"), 1),
                WorkCount.of("to-translate", WorkScope.language("pt-BR"), 3),
                WorkCount.of("needs-review", WorkScope.language("pt-BR"), 1),
                WorkCount.of("to-translate", WorkScope.language("zh-Hant-TW"), 2),
                WorkCount.of("outdated", WorkScope.language("zh-Hant-TW"), 1),
                WorkCount.of("problems", WorkScope.language("zh-Hant-TW"), 1),
                WorkCount.of("to-write", WorkScope.language("en"), 1),
                WorkCount.of("made-outdated", WorkScope.language("en"), 1),
                WorkCount.of("without-note", WorkScope.language("en"), 2),
                WorkCount.of("source-problems", WorkScope.language("en"), 1));
    }

    @Test
    @DisplayName("every key of rules.json is valid or invalid as the file says")
    void keyRules() throws IOException {
        for (final JsonNode rule : rules().get("keys")) {
            final String key = rule.get("value").asString();

            assertThat(TranslationTable.isValidKey(key)).as("key %s", MAPPER.writeValueAsString(key))
                    .isEqualTo(rule.get("valid").asBoolean());
        }
    }

    @Test
    @DisplayName("every locale of rules.json is valid or invalid as the file says")
    void localeRules() throws IOException {
        for (final JsonNode rule : rules().get("locales")) {
            final String locale = rule.get("value").asString();

            assertThat(TranslationTable.isValidLocale(locale)).as("locale %s", MAPPER.writeValueAsString(locale))
                    .isEqualTo(rule.get("valid").asBoolean());
        }
    }

    @Test
    @DisplayName("every speaker of rules.json is valid or invalid as the file says")
    void speakerRules() throws IOException {
        for (final JsonNode rule : rules().get("speakers")) {
            final String speaker = rule.get("value").asString();

            assertThat(TranslationTable.isValidSpeaker(speaker)).as("speaker %s", MAPPER.writeValueAsString(speaker))
                    .isEqualTo(rule.get("valid").asBoolean());
        }
    }

    @Test
    @DisplayName("every hash of rules.json is valid or invalid as the file says")
    void hashRules() throws IOException {
        for (final JsonNode rule : rules().get("hashes")) {
            final String hash = rule.get("value").asString();

            assertThat(TextHash.isValid(hash)).as("hash %s", hash).isEqualTo(rule.get("valid").asBoolean());
        }
    }

    @Test
    @DisplayName("every text of hashes.json has the hash the file says")
    void hashes() throws IOException {
        final JsonNode cases = fixture("hashes.json").get("hashes");

        assertThat(cases).hasSizeGreaterThan(20);
        for (final JsonNode hash : cases) {
            assertThat(TextHash.of(hash.get("text").asString())).as(hash.get("case").asString())
                    .isEqualTo(hash.get("hash").asString());
        }
    }

    @Test
    @DisplayName("every case of checks.json has exactly the findings the file says, in order")
    void checks() throws IOException {
        final JsonNode cases = fixture("checks.json").get("checks");
        final Set<String> seen = new TreeSet<>();

        for (final JsonNode check : cases) {
            final JsonNode source = check.get("source");
            final String text = check.get("text").asString();
            final OptionalInt maxLength = check.has("maxLength") ? OptionalInt.of(check.get("maxLength").asInt())
                    : OptionalInt.empty();
            final List<TranslationChecks.Finding> findings = check.path("isSource").asBoolean(false)
                    ? TranslationChecks.source(text, maxLength)
                    : TranslationChecks.target(source.isNull() ? null : source.asString(), text, maxLength);
            final List<String> expected = new ArrayList<>();
            for (final JsonNode finding : check.get("findings")) {
                expected.add(finding.get("id").asString() + ":" + finding.get("severity").asString());
                seen.add(finding.get("id").asString());
            }

            assertThat(findings).as(check.get("case").asString())
                    .extracting(finding -> finding.check().id() + ":" + finding.severity().id())
                    .containsExactlyElementsOf(expected);
        }
        assertThat(seen).as("every check has a case").containsExactlyInAnyOrderElementsOf(
                Arrays.stream(TranslationChecks.Check.values()).map(TranslationChecks.Check::id).toList());
    }

    @Test
    @DisplayName("every table of rules.json fails to decode with the rule it breaks")
    void tableRules() throws IOException {
        for (final JsonNode rule : rules().get("tables")) {
            final String name = rule.get("rule").asString();
            final DataResult<TranslationTable> result = decode(rule.get("content"));

            assertThat(RULE_MESSAGES).as("rule of %s", rule.get("case").asString()).containsKey(name);
            assertThat(result.isError()).as("%s decodes", rule.get("case").asString()).isTrue();
            assertThat(result.error().orElseThrow()).as(rule.get("case").asString())
                    .contains(RULE_MESSAGES.get(name));
        }
    }

    @Test
    @DisplayName("rules.json has a case for every rule of a stored table, and for no other")
    void tableRulesAreComplete() throws IOException {
        final Set<String> covered = new TreeSet<>();
        for (final JsonNode rule : rules().get("tables")) {
            covered.add(rule.get("rule").asString());
        }

        assertThat(covered).isEqualTo(new TreeSet<>(RULE_MESSAGES.keySet()));
    }

    /**
     * Returns a table that uses every feature of the stored form: five locales with region and script subtags,
     * non-ASCII texts with characters outside the Basic Multilingual Plane, escapes, white space only texts, missing
     * texts, notes, a speaker, a maximum length, an earlier source, a key of the maximum length, reviews, texts with
     * a basis, a draft, a current and a voided approval, dismissed warnings and a reason, unknown fields on the
     * table, on an entry and on a text, and two contributions of other modules on an entry.
     *
     * @return the table
     */
    @NotNull
    private static TranslationTable maximalTable() {
        final Map<String, JsonNode> entryFields = new LinkedHashMap<>();
        entryFields.put("layout", MAPPER.readTree("{\"screen\":\"title\",\"limits\":[12,2.5,null],\"empty\":{}}"));
        entryFields.put("legacyFlag", MAPPER.readTree("true"));
        final Map<String, JsonNode> tableFields = new LinkedHashMap<>();
        tableFields.put("glossary", MAPPER.readTree("[{\"term\":\"Mira\",\"locked\":true},\"Glazz\"]"));
        tableFields.put("style", MAPPER.readTree("\"formal\""));
        final String start = "e4bb9f1ece9af926";
        final String begin = "09b538d1d0faee75";
        final Map<String, TranslationTable.Text> startTexts = new LinkedHashMap<>();
        startTexts.put("en", TranslationTable.Text.of("Start"));
        startTexts.put("de", new TranslationTable.Text("Los, „jetzt“", Optional.of(start), false,
                Optional.of("724c66fe896a9679"), List.of("punctuation", "futureCheck"), Optional.empty(), Map.of()));
        startTexts.put("ja", new TranslationTable.Text("スタート", Optional.of(start), true, Optional.empty(), List.of(),
                Optional.of("Write it as on the logo, in katakana"), Map.of()));
        startTexts.put("pt-BR", new TranslationTable.Text("Começar", Optional.of(start), false,
                Optional.of("ffd178ad7071d515"), List.of(), Optional.empty(),
                Map.of("origin", MAPPER.readTree("{\"tool\":\"memory\",\"score\":0.82}"))));
        startTexts.put("zh-Hant-TW", new TranslationTable.Text("開始", Optional.of(begin), false, Optional.empty(),
                List.of(), Optional.empty(), Map.of()));
        return new TranslationTable("en", List.of("en", "de", "ja", "pt-BR", "zh-Hant-TW"), List.of(
                new TranslationTable.Entry("019a0000-0000-7000-8000-000000000001", "menu.start", startTexts,
                        Optional.of("Main menu button 🎮"), Optional.of("Narrator 🎙"), OptionalInt.of(12),
                        Map.of(begin, "Begin"), entryFields, List.of(
                                new ContributedPayload(PayloadType.of(ModuleId.of("acme.cast"), "line"),
                                        new DataVersion(3), MAPPER.readTree("{\"mood\":\"calm\",\"takes\":[1,2]}")),
                                new ContributedPayload(PayloadType.of(ModuleId.of("acme.voices"), "take"),
                                        new DataVersion(1), MAPPER.readTree("\"vo/narrator/start.ogg\"")))),
                new TranslationTable.Entry("019a0000-0000-7000-8000-000000000002", "k".repeat(196) + ".end",
                        Fixtures.texts("en", "Play 🎮 𝄞 𠮷", "ja",
                                "𠮷野家"), Optional.empty()),
                new TranslationTable.Entry("019a0000-0000-7000-8000-000000000003", "dialog/intro:line_1-a",
                        Map.of(), Optional.of("Line one\nline\ttwo, \"quoted\" \\ and </script>")),
                new TranslationTable.Entry("019a0000-0000-7000-8000-000000000004", "hud.blank",
                        Fixtures.texts("en", " ", "de", " ", "zh-Hant-TW", " \u0007"), Optional.empty())),
                true, tableFields);
    }

    /**
     * Writes a JSON value as the golden file stores it, with a final line feed.
     *
     * @param value the value
     * @return the text
     */
    @NotNull
    private static String write(@NotNull final JsonNode value) {
        return MAPPER.writer().with(PRINTER).writeValueAsString(value) + "\n";
    }

    /**
     * Decodes a stored table with the module's codec.
     *
     * @param stored the stored form
     * @return the result
     */
    @NotNull
    private static DataResult<TranslationTable> decode(@NotNull final JsonNode stored) {
        return TranslationTable.CODEC.parse(JsonNodeOps.INSTANCE, stored);
    }

    /**
     * Reads {@code rules.json} from the test class path.
     *
     * @return the rules
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static JsonNode rules() throws IOException {
        return fixture("rules.json");
    }

    /**
     * Reads a fixture of the contract directory from the test class path.
     *
     * @param name the file name
     * @return the parsed JSON
     * @throws IOException if the file cannot be read
     */
    @NotNull
    static JsonNode fixture(@NotNull final String name) throws IOException {
        try (InputStream input = Objects.requireNonNull(WebContractTest.class.getResourceAsStream(
                "/contract/" + name), "contract/" + name)) {
            return MAPPER.readTree(input);
        }
    }
}
