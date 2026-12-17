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

package de.splatgames.parison.module.api.release;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Level;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.media.Screenshot;
import de.splatgames.parison.module.api.media.ScreenshotDefinition;
import de.splatgames.parison.module.api.media.ScreenshotSpec;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of releases and screenshots and the checks that leave a broken one out with a warning.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ReleaseDeclarationTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.maps");

    /**
     * The map document type.
     */
    private static final DocumentType<Level> MAP = DocumentType.of(ID, "map", Level.class);

    /**
     * A document type of another module.
     */
    private static final DocumentType<Level> FOREIGN = DocumentType.of(ModuleId.of("acme.other"), "map",
            Level.class);

    /**
     * A document type of the module that it does not declare.
     */
    private static final DocumentType<Level> UNDECLARED = DocumentType.of(ID, "region", Level.class);

    @Test
    @DisplayName("a module without releases has empty release notes, and releases never reach the manifest")
    void absentIsQuiet() {
        final ModuleDefinition definition = definition(module -> {
        });
        assertThat(definition.releases()).isEmpty();
        assertThat(definition.screenshots()).isEmpty();
        assertThat(definition.releaseNotes().warnings()).isEmpty();
        assertThat(definition.releaseNotes().version()).contains(SemanticVersion.parse("1.2.0"));
        assertThat(definition.releaseNotes()).hasToString("ReleaseNotes[0 releases, 0 warnings]");

        final ModuleDefinition with = definition(module -> module.release("1.0.0").entry(ChangeKind.FIXED, "a")
                .text("A fix."));
        assertThat(ModuleManifest.of(with, Entry.class).toJson()).isEqualTo(ModuleManifest.of(definition(module -> {
        }), Entry.class).toJson());
    }

    @Test
    @DisplayName("collects a release with its date, a highlight with everything it can have, and its entries")
    void collects() {
        final ModuleDefinition definition = definition(module -> {
            module.illustration("place");
            module.screenshot("bucket").alt("A bucket").alt("de", "Ein Eimer").dark().languages("de", "ja")
                    .languages("pt-BR");
            module.release("1.1.0")
                    .on("2026-11-28")
                    .highlight(ChangeKind.IMPROVED, "bucket")
                    .title("Fill an area").title("de", "Fläche füllen")
                    .text("The bucket fills connected tiles.").text("de", "Der Eimer füllt verbundene Kacheln.")
                    .illustration("place").screenshot("bucket")
                    .forActivities("paint").forActivities("place").forAdministrators()
                    .opens(MAP).documentation("https://docs.example.com/maps/bucket#fill")
                    .and()
                    .entry(ChangeKind.FIXED, "undo").text("Undo works.").forDocumentTypes(MAP)
                    .and()
                    .entry(ChangeKind.CHANGED, "states").text("States are renamed.").forEveryone().forEveryone()
                    .opensPlace("tile-palette");
        });

        assertThat(definition.releaseNotes().warnings()).isEmpty();
        final ReleaseDefinition release = definition.releases().getFirst();
        assertThat(release.version()).isEqualTo(SemanticVersion.parse("1.1.0"));
        assertThat(release.date()).contains(LocalDate.of(2026, 11, 28));
        assertThat(release.patch()).isFalse();
        assertThat(release).hasToString("ReleaseDefinition[1.1.0, 1 highlight, 2 entries]");
        final ReleaseEntry highlight = release.highlights().getFirst();
        assertThat(highlight.highlight()).isTrue();
        assertThat(highlight.kind()).isEqualTo(ChangeKind.IMPROVED);
        assertThat(highlight.title().orElseThrow().in("de")).isEqualTo("Fläche füllen");
        assertThat(highlight.text().text()).isEqualTo("The bucket fills connected tiles.");
        assertThat(highlight.illustration()).contains("place");
        assertThat(highlight.screenshot()).contains("bucket");
        assertThat(highlight.audience().activities()).containsExactly("paint", "place");
        assertThat(highlight.audience().administrators()).isTrue();
        assertThat(highlight.opens()).contains(new ReleaseTarget(ReleaseTarget.Kind.DOCUMENT_TYPE, "map"));
        assertThat(highlight.documentation()).contains(URI.create("https://docs.example.com/maps/bucket#fill"));
        assertThat(highlight).hasToString("ReleaseEntry[IMPROVED bucket, highlight]");
        assertThat(release.entries()).extracting(ReleaseEntry::id).containsExactly("undo", "states");
        assertThat(release.entry("undo").orElseThrow().audience().documentTypes()).containsExactly("map");
        assertThat(release.entry("undo").orElseThrow().title()).isEmpty();
        assertThat(release.entry("states").orElseThrow().audience().everyone()).isTrue();
        assertThat(release.entry("states").orElseThrow().opens()).contains(new ReleaseTarget(
                ReleaseTarget.Kind.PLACE, "tile-palette"));
        assertThat(release.all()).extracting(ReleaseEntry::id).containsExactly("bucket", "undo", "states");
        assertThat(release.entry("missing")).isEmpty();
        final ScreenshotDefinition bucket = definition.releaseNotes().screenshot("bucket").orElseThrow();
        assertThat(bucket.languages()).containsExactly("de", "ja", "pt-BR");
        assertThat(bucket.dark()).isTrue();
        assertThat(bucket.variants()).hasSize(8);
        assertThat(bucket.entry(bucket.variants().get(3), Screenshot.Format.WEBP))
                .isEqualTo("META-INF/parison/screenshots/bucket.de.dark.webp");
        assertThat(definition.releaseNotes().illustrations()).extracting(IllustrationDefinition::name)
                .containsExactly("place");
    }

    @Test
    @DisplayName("releases come newest first whatever their declaration order, and one is found by version")
    void ordersNewestFirst() {
        final ModuleDefinition definition = definition(module -> {
            module.release("0.9.0").entry(ChangeKind.NEW, "a").text("A.");
            module.release("1.2.0").entry(ChangeKind.NEW, "b").text("B.");
            module.release("1.0.0-rc.1").entry(ChangeKind.NEW, "c").text("C.");
            module.release("1.0.0").entry(ChangeKind.NEW, "d").text("D.");
        });

        assertThat(definition.releases()).extracting(release -> release.version().toString())
                .containsExactly("1.2.0", "1.0.0", "1.0.0-rc.1", "0.9.0");
        assertThat(definition.releaseNotes().release("1.0.0-rc.1")).isPresent();
        assertThat(definition.releaseNotes().release("2.0.0")).isEmpty();
    }

    @Test
    @DisplayName("a release above the module's version is left out, the module's snapshot marker aside")
    void refusesNewsFromTheFuture() {
        final ModuleDefinition snapshot = ModuleDefinition.of(module -> {
            module.id(ID).version("1.2.0-SNAPSHOT").requiresHost("^0.1").displayName("Maps");
            module.release("1.2.0").entry(ChangeKind.NEW, "a").text("A.");
            module.release("1.2.1").entry(ChangeKind.NEW, "b").text("B.");
        });

        assertThat(snapshot.releases()).extracting(release -> release.version().toString()).containsExactly("1.2.0");
        assertThat(snapshot.releaseNotes().warnings()).containsExactly("The release 1.2.1 is left out: it is above "
                + "the version 1.2.0 of its owner; a release is declared in the version it comes out in");
    }

    @Test
    @DisplayName("a release of a snapshot version, or of a version too long to keep, is left out")
    void refusesSnapshotsAndLongVersions() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(ID).version("1.2.0-SNAPSHOT").requiresHost("^0.1").displayName("Maps");
            module.release("1.2.0-SNAPSHOT").entry(ChangeKind.NEW, "a").text("A.");
            module.release("1.1.0-" + "a".repeat(64)).entry(ChangeKind.NEW, "b").text("B.");
            module.release("1.1.0").entry(ChangeKind.NEW, "c").text("C.");
        });

        assertThat(definition.releases()).extracting(release -> release.version().toString()).containsExactly("1.1.0");
        assertThat(definition.releaseNotes().warnings()).containsExactly(
                "The release 1.2.0-SNAPSHOT is left out: its version is a snapshot; a release is declared in the "
                        + "version it comes out in, such as 1.2.0",
                "The release 1.1.0-" + "a".repeat(64) + " is left out: its version has 70 characters; a version "
                        + "has at most 64");
    }

    @Test
    @DisplayName("a module version too long to keep refuses the module")
    void refusesLongModuleVersions() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.id(ID).version("1.0.0-" + "a".repeat(59))
                .requiresHost("^0.1").displayName("Maps")))
                .isInstanceOf(ModuleDefinitionException.class)
                .hasMessageContaining("The module version has 65 characters; a version has at most 64");
    }

    @Test
    @DisplayName("a patch release with a highlight is left out, and the module still loads")
    void keepsHighlightsOutOfPatches() {
        final ModuleDefinition definition = definition(module -> module.release("1.1.1").highlight("a")
                .title("A").text("A."));

        assertThat(definition.releases()).isEmpty();
        assertThat(definition.releaseNotes().warnings()).containsExactly("The release 1.1.1 is left out: it is a "
                + "patch release and has highlights; a patch release never opens the page of news, so make them "
                + "entries or release a minor version");
        final ModuleDefinition patch = definition(module -> module.release("1.1.1").entry(ChangeKind.FIXED, "a")
                .text("A."));
        assertThat(patch.releases().getFirst().patch()).isTrue();
    }

    @Test
    @DisplayName("a release has at most 3 highlights and 24 entries, and at least one of either")
    void limitsTheSize() {
        final ModuleDefinition atLimit = definition(module -> {
            final ReleaseSpec release = module.release("1.0.0");
            for (int index = 0; index < 3; index++) {
                release.highlight("h" + index).title("H").text("H.");
            }
            for (int index = 0; index < 24; index++) {
                release.entry(ChangeKind.FIXED, "e" + index).text("E.");
            }
        });
        assertThat(atLimit.releases().getFirst().highlights()).hasSize(3);
        assertThat(atLimit.releases().getFirst().entries()).hasSize(24);

        assertThat(warnings(module -> {
            final ReleaseSpec release = module.release("1.0.0");
            for (int index = 0; index < 4; index++) {
                release.highlight("h" + index).title("H").text("H.");
            }
            for (int index = 0; index < 25; index++) {
                release.entry(ChangeKind.FIXED, "e" + index).text("E.");
            }
            module.release("0.9.0").on("2026-01-01");
        })).containsExactly("The release 1.0.0 is left out: it has 4 highlights; the maximum is 3, so make the "
                + "others entries; it has 25 entries; the maximum is 24, so group small changes into one entry",
                "The release 0.9.0 is left out: it declares no highlight, no feature and no entry");
    }

    @Test
    @DisplayName("the newest 64 releases are kept and the older ones are named")
    void keepsTheNewest64() {
        final ModuleDefinition definition = definition(module -> {
            for (int index = 0; index < 66; index++) {
                module.release("0." + index + ".0").entry(ChangeKind.FIXED, "e").text("E.");
            }
        });

        assertThat(definition.releases()).hasSize(64);
        assertThat(definition.releases().getLast().version().toString()).isEqualTo("0.2.0");
        assertThat(definition.releaseNotes().warnings()).containsExactly("Only the newest 64 releases are kept; "
                + "0.1.0, 0.0.0 are left out, so remove them from the declaration");
    }

    @Test
    @DisplayName("a version, a date and an id are checked, and a repeated version keeps its first declaration")
    void checksIdentity() {
        assertThat(warnings(module -> {
            module.release("one").entry(ChangeKind.FIXED, "a").text("A.");
            module.release("1.0.0").on("2026-11-28").on("2026-11-29").entry(ChangeKind.FIXED, "a").text("A.");
            module.release("0.9.0").on("28.11.2026").entry(ChangeKind.FIXED, "Bad").text("A.").and()
                    .entry(ChangeKind.FIXED, "b").text("B.").and().entry(ChangeKind.NEW, "b").text("B.");
            module.release("0.8.0").entry(ChangeKind.FIXED, "a").text("A.");
            module.release("0.8.0").entry(ChangeKind.FIXED, "b").text("B.");
        })).containsExactly(
                "The release one is left out: Invalid version \"one\": expected MAJOR.MINOR.PATCH, for example "
                        + "1.0.0",
                "The release 1.0.0 is left out: its date is declared 2 times; declare it once",
                "The release 0.9.0 is left out: its date \"28.11.2026\" is no ISO date such as 2026-11-28; the id of "
                        + "entry Bad is invalid; use 1 to 64 lower-case letters, digits and single inner hyphens, "
                        + "starting with a letter; the id b is declared more than once in the release",
                "The release 0.8.0 is left out: it is declared more than once; the first declaration is kept");
    }

    @Test
    @DisplayName("a highlight is NEW or IMPROVED with a title; an entry may have a title but no picture")
    void checksHighlightsAndEntries() {
        assertThat(warnings(module -> {
            module.illustration("place");
            module.release("1.0.0").highlight(ChangeKind.FIXED, "a").title("A").text("A.").and()
                    .highlight("b").text("B.").and()
                    .entry(ChangeKind.NEW, "c").title("C").text("C.").illustration("place").screenshot("x").and()
                    .entry(ChangeKind.NEW, "d").forEveryone();
        })).containsExactly("The release 1.0.0 is left out: highlight a: a highlight is NEW or IMPROVED, not FIXED; "
                + "declare it with entry(...); highlight b: the title is missing; declare it with "
                + ".title(\"What changed, in a few words\"); entry c: an entry has no illustration; only a highlight "
                + "or a feature shows a picture; entry c: an entry has no screenshot; only a highlight or a feature "
                + "shows a picture; entry d: the text is missing; declare it with .text(\"What people can do now\")");
    }

    @Test
    @DisplayName("a highlight plays one live demo beside its illustration; an entry plays none")
    void checksDemos() {
        final ModuleDefinition fine = definition(module -> {
            module.illustration("place");
            module.release("1.0.0").highlight("a").title("A").text("A.").illustration("place").demo("place-a-pin");
        });
        assertThat(fine.releases().getFirst().highlights().getFirst().demo()).contains("place-a-pin");

        assertThat(warnings(module -> {
            module.illustration("place");
            module.release("1.0.0").highlight("a").title("A").text("A.").demo("bare").and()
                    .highlight("b").title("B").text("B.").illustration("place").demo("Bad Name").and()
                    .highlight("c").title("C").text("C.").illustration("place").demo("one").demo("two").and()
                    .entry(ChangeKind.NEW, "d").text("D.").demo("line").forEveryone();
        })).containsExactly("The release 1.0.0 is left out: highlight a: it names a demo but no illustration; the "
                + "illustration is what people see where the demo cannot run, so declare one with illustration(...); "
                + "highlight b: it names the demo \"Bad Name\"; a demo's name is a lower-case letter, then up to 47 "
                + "lower-case letters, digits or hyphens, as its contribution id in shell/demo@1; highlight c: it "
                + "names 2 demos; name one; entry d: an entry has no demo; only a highlight or a feature plays one");
    }

    @Test
    @DisplayName("texts follow the rules of short texts: length, line breaks, blanks and language tags")
    void checksTexts() {
        final String title80 = "t".repeat(80);
        final String text200 = "x".repeat(200);
        final ModuleDefinition atLimit = definition(module -> module.release("1.0.0").highlight("a")
                .title(title80).text(text200).text("de", text200));
        assertThat(atLimit.releases()).hasSize(1);

        assertThat(warnings(module -> module.release("1.0.0").highlight("a").title(title80 + "t")
                .text(text200 + "x").text("de", "Zeile\nzwei").text("de", "Doppelt").text("not a tag", "x")
                .and().highlight("b").title(" ").title("A").text("B.").text("ja", "\t")))
                .containsExactly("The release 1.0.0 is left out: highlight a: the text is 201 characters long, the "
                        + "maximum is 200; highlight a: the text for de contains a line break or another control "
                        + "character; highlight a: the text is translated more than once for de; highlight a: the "
                        + "tag \"not a tag\" of the text is not a well-formed BCP 47 language tag; highlight a: the "
                        + "title is 81 characters long, the maximum is 80; highlight b: the text for ja is blank; "
                        + "highlight b: the title is declared 2 times; declare it once");
    }

    @Test
    @DisplayName("an entry names its own activities and document types, and everyone only alone")
    void checksAudiences() {
        assertThat(warnings(module -> module.release("1.0.0")
                .entry(ChangeKind.FIXED, "a").text("A.").forActivities("paint", "fly", "paint").and()
                .entry(ChangeKind.FIXED, "b").text("B.").forDocumentTypes(MAP, FOREIGN, UNDECLARED, MAP).and()
                .entry(ChangeKind.FIXED, "c").text("C.").forEveryone().forAdministrators().and()
                .entry(ChangeKind.ACTION_NEEDED, "d").text("D.").and()
                .highlight("e").title("E").text("E.").forAdministrators()))
                .containsExactly("The release 1.0.0 is left out: entry a: it names the activity \"fly\", which the "
                        + "module does not declare; entry a: it names the activity paint more than once; entry b: it "
                        + "names the document type acme.other:map, which belongs to another module; entry b: it "
                        + "names the document type acme.maps:region, which the module does not declare; entry b: it "
                        + "names the document type acme.maps:map more than once; entry c: forEveryone() reaches "
                        + "everyone already; name no other audience with it; entry d: an ACTION_NEEDED entry names "
                        + "whom it concerns; add forAdministrators() or another audience; highlight e: a highlight "
                        + "for administrators alone reaches no page of news; make it an entry");
    }

    @Test
    @DisplayName("pictures and the place to show are declared by the module, one each")
    void checksPicturesAndTargets() {
        assertThat(warnings(module -> {
            module.illustration("place");
            module.release("1.0.0")
                    .highlight("a").title("A").text("A.").illustration("missing").screenshot("absent").and()
                    .highlight("b").title("B").text("B.").illustration("place").illustration("place").and()
                    .entry(ChangeKind.FIXED, "c").text("C.").opens(MAP).opensPlace("palette").and()
                    .entry(ChangeKind.FIXED, "d").text("D.").opensPlace("Palette").and()
                    .entry(ChangeKind.FIXED, "e").text("E.").opens(UNDECLARED);
        })).containsExactly("The release 1.0.0 is left out: highlight a: it names the illustration \"missing\", which "
                + "is not declared or is left out; declare it with illustration(\"missing\"); highlight a: it names "
                + "the screenshot \"absent\", which is not declared or is left out; declare it with "
                + "screenshot(\"absent\"); highlight b: it names 2 illustrations; name one; entry c: it declares 2 "
                + "places to show; declare one; entry d: the place \"Palette\" is no place name; use lower-case "
                + "letters, digits and single inner hyphens, starting with a letter; entry e: it names the document "
                + "type acme.maps:region, which the module does not declare");
    }

    @Test
    @DisplayName("a module opens Parison's places as Parison does, a server's place only for administrators")
    void opensParisonPlaces() {
        final ModuleDefinition definition = definition(module -> module.release("1.0.0")
                .highlight("languages").title("Languages").text("Lines follow the languages.").forActivities("paint")
                .opens(ParisonPlace.PROJECT_LANGUAGES).and()
                .entry(ChangeKind.NEW, "account").text("A.").forEveryone().opens(ParisonPlace.ACCOUNT).and()
                .entry(ChangeKind.ACTION_NEEDED, "modules").text("M.").forActivities("place").forAdministrators()
                .opens(ParisonPlace.SERVER_MODULES));

        assertThat(definition.releaseNotes().warnings()).isEmpty();
        final ReleaseDefinition release = definition.releases().getFirst();
        assertThat(release.all()).extracting(entry -> entry.opens().orElseThrow()).containsExactly(
                new ReleaseTarget(ReleaseTarget.Kind.PARISON_PLACE, "project-languages"),
                new ReleaseTarget(ReleaseTarget.Kind.PARISON_PLACE, "account"),
                new ReleaseTarget(ReleaseTarget.Kind.PARISON_PLACE, "server-modules"));

        assertThat(warnings(module -> module.release("1.0.0")
                .entry(ChangeKind.NEW, "a").text("A.").forActivities("paint").opens(ParisonPlace.SERVER_PEOPLE).and()
                .entry(ChangeKind.NEW, "b").text("B.").forEveryone().opens(ParisonPlace.SERVER_SETTINGS).and()
                .entry(ChangeKind.NEW, "c").text("C.").opens(ParisonPlace.SERVER_SIGN_IN).and()
                .entry(ChangeKind.NEW, "d").text("D.").opens(MAP).opens(ParisonPlace.ACCOUNT)))
                .containsExactly("The release 1.0.0 is left out: entry a: it opens ParisonPlace.SERVER_PEOPLE, a "
                        + "place of the server that only administrators can open; add forAdministrators() to the "
                        + "audience or open another place; entry b: it opens ParisonPlace.SERVER_SETTINGS, a place of "
                        + "the server that only administrators can open; add forAdministrators() to the audience or "
                        + "open another place; entry c: it opens ParisonPlace.SERVER_SIGN_IN, a place of the server "
                        + "that only administrators can open; add forAdministrators() to the audience or open another "
                        + "place; entry d: it declares 2 places to show; declare one");
    }

    @Test
    @DisplayName("Parison's notes open its places through the same typed target and never a place by name")
    void hostNotesOpenParisonPlaces() {
        final ReleaseNotes notes = ReleaseNotes.declare("0.5.0", List.of(), spec -> {
            spec.release("0.5.0")
                    .entry(ChangeKind.NEW, "people").text("P.").forAdministrators().opens(ParisonPlace.SERVER_PEOPLE)
                    .and()
                    .entry(ChangeKind.NEW, "work").text("W.").opens(ParisonPlace.HOW_I_WORK);
            spec.release("0.4.0").entry(ChangeKind.NEW, "a").text("A.").forAdministrators()
                    .opensPlace("server-modules").and()
                    .entry(ChangeKind.NEW, "b").text("B.").opensPlace("tile-palette").and()
                    .entry(ChangeKind.NEW, "c").text("C.").forEveryone().opens(ParisonPlace.SERVER_MODULES);
        });

        assertThat(notes.releases()).extracting(release -> release.version().toString()).containsExactly("0.5.0");
        assertThat(notes.releases().getFirst().all()).extracting(entry -> entry.opens().orElseThrow())
                .containsExactly(new ReleaseTarget(ReleaseTarget.Kind.PARISON_PLACE, "server-people"),
                        new ReleaseTarget(ReleaseTarget.Kind.PARISON_PLACE, "how-i-work"));
        assertThat(notes.warnings()).containsExactly("The release 0.4.0 is left out: entry a: it opens the place "
                + "\"server-modules\" by name, but Parison has no places of a module; open one of its own with "
                + "opens(ParisonPlace.SERVER_MODULES); entry b: it opens the place \"tile-palette\" by name, but "
                + "Parison has no places of a module; open one of its own with opens(ParisonPlace); entry c: it "
                + "opens ParisonPlace.SERVER_MODULES, a place of the server that only administrators can open; add "
                + "forAdministrators() to the audience or open another place");
    }

    @Test
    @DisplayName("every one of Parison's places has a unique valid name that finds it again")
    void namesParisonPlaces() {
        for (final ParisonPlace place : ParisonPlace.values()) {
            assertThat(ReleaseRecorder.isValidName(place.placeName())).as(place.name()).isTrue();
            assertThat(ParisonPlace.byName(place.placeName())).contains(place);
            assertThat(place.scope() == ParisonPlace.Scope.SERVER).as(place.name())
                    .isEqualTo(place.placeName().startsWith("server-"));
        }
        assertThat(ParisonPlace.byName("server")).isEmpty();
        assertThatThrownBy(() -> ParisonPlace.byName(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("up to 3 documentation addresses, https, with a host, no credentials, at most 300 ASCII characters")
    void checksDocumentation() {
        final String longest = "https://docs.example.com/" + "a".repeat(300 - 25);
        assertThat(definition(module -> module.release("1.0.0").entry(ChangeKind.FIXED, "a").text("A.")
                .documentation(longest)).releases().getFirst().entries().getFirst().documentation())
                .contains(URI.create(longest));

        assertThat(warnings(module -> module.release("1.0.0")
                .entry(ChangeKind.FIXED, "a").text("A.").documentation("http://docs.example.com/a").and()
                .entry(ChangeKind.FIXED, "b").text("B.").documentation("https://user:secret@docs.example.com/").and()
                .entry(ChangeKind.FIXED, "c").text("C.").documentation("https://dоcs.example.com/").and()
                .entry(ChangeKind.FIXED, "d").text("D.").documentation(longest + "a").and()
                .entry(ChangeKind.FIXED, "e").text("E.").documentation("https:///path").and()
                .entry(ChangeKind.FIXED, "f").text("F.").documentation("https://docs.example.com/a b").and()
                .entry(ChangeKind.FIXED, "g").text("G.").documentation("javascript:alert(1)").and()
                .entry(ChangeKind.FIXED, "h").text("H.").documentation("https://a.example.com/")
                .documentation("https://b.example.com/").documentation("https://c.example.com/")
                .documentation("https://d.example.com/").and()
                .entry(ChangeKind.FIXED, "j").text("J.").documentation("https://a.example.com/")
                .documentation("https://a.example.com/").and()
                .entry(ChangeKind.FIXED, "i").text("I.").documentation("https://docs.example.com/[")))
                .containsExactly("The release 1.0.0 is left out: entry a: the documentation address "
                        + "http://docs.example.com/a does not start with https://; Parison links only to https "
                        + "addresses; entry b: the documentation address https://user:secret@docs.example.com/ "
                        + "carries a user name or password; remove it; entry c: the documentation address contains a "
                        + "space, a control character or a character outside ASCII; write a host in other scripts in "
                        + "its xn-- form and escape the path; entry d: the documentation address is 301 characters "
                        + "long, the maximum is 300; entry e: the documentation address https:///path has no host "
                        + "Parison can read; entry f: the documentation address contains a space, a control character "
                        + "or a character outside ASCII; write a host in other scripts in its xn-- form and escape "
                        + "the path; entry g: the documentation address javascript:alert(1) does not start with "
                        + "https://; Parison links only to https addresses; entry h: it declares 4 documentation "
                        + "addresses; the maximum is 3; entry j: it declares the documentation address "
                        + "https://a.example.com/ more than once; entry i: the documentation address "
                        + "https://docs.example.com/[ is malformed: Illegal character in path");
    }

    @Test
    @DisplayName("texts that lack a language of the module's name are noted, and the release is kept")
    void notesMissingTranslations() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Maps").displayName("de", "Karten")
                    .displayName("ja", "マップ");
            module.screenshot("bucket").alt("A bucket").alt("de", "Ein Eimer");
            module.release("1.0.0").highlight("a").title("A").title("de", "A").title("ja", "A").text("A.")
                    .text("DE", "A.").and().entry(ChangeKind.FIXED, "b").text("B.");
        });

        assertThat(definition.releases()).hasSize(1);
        assertThat(definition.releaseNotes().warnings()).isEmpty();
        assertThat(definition.releaseNotes().untranslated()).containsExactly(
                "The alternative text of screenshot bucket has no translation for ja; people in these languages "
                        + "read the owner's own text",
                "The release 1.0.0: highlight a has no translation for ja; people in these languages read the "
                        + "owner's own text",
                "The release 1.0.0: entry b has no translation for de, ja; people in these languages read the "
                        + "owner's own text");
        // The same as the texts themselves, so a page can name them in its reader's language: a title for a highlight.
        assertThat(definition.releaseNotes().untranslatedTexts()).extracting(missing -> missing.text().text()
                + " " + missing.languages()).containsExactly("A bucket [ja]", "A [ja]", "B. [de, ja]");
    }

    @Test
    @DisplayName("a broken screenshot is left out with a warning, and so is every release that shows it")
    void leavesOutBrokenScreenshots() {
        final ModuleDefinition definition = definition(module -> {
            module.screenshot("Bad").alt("A");
            module.screenshot("bucket").dark();
            module.screenshot("brush").alt("A brush").languages("de", "not a tag", "DE");
            module.screenshot("pen").alt("A pen").languages("de", "fr", "it", "es", "pt", "nl", "sv", "da",
                    "fi");
            module.screenshot("pen").alt("A pen");
            module.screenshot("eraser").alt("An eraser");
            module.release("1.0.0").highlight("a").title("A").text("A.").screenshot("bucket");
            module.release("0.9.0").highlight("a").title("A").text("A.").screenshot("eraser");
        });

        assertThat(definition.screenshots()).extracting(ScreenshotDefinition::name).containsExactly("eraser");
        assertThat(definition.releases()).extracting(release -> release.version().toString())
                .containsExactly("0.9.0");
        assertThat(definition.releaseNotes().warnings()).containsExactly(
                "The screenshot Bad is left out: the name is invalid; use 1 to 64 lower-case letters, digits and "
                        + "single inner hyphens, starting with a letter",
                "The screenshot bucket is left out: the alternative text is missing; declare it with "
                        + ".alt(\"What the picture shows\")",
                "The screenshot brush is left out: the language \"not a tag\" is not a well-formed BCP 47 language "
                        + "tag; the language DE is named more than once",
                "The screenshot pen is left out: it comes in 9 languages; the maximum is 8",
                "The screenshot pen is left out: it is declared more than once",
                "The release 1.0.0 is left out: highlight a: it names the screenshot \"bucket\", which is not "
                        + "declared or is left out; declare it with screenshot(\"bucket\")");
    }

    @Test
    @DisplayName("an alternative text is no file name and does not repeat the title of the highlight that shows it")
    void checksAlternativeTexts() {
        final ModuleDefinition definition = definition(module -> {
            module.screenshot("named").alt("bucket.png");
            module.screenshot("translated").alt("A bucket").alt("de", "Eimer.WEBP");
            module.screenshot("titled").alt("Fill an area.");
            module.screenshot("fine").alt("A meadow filled with one click");
            module.release("1.1.0").highlight("a").title("Fill an area").text("A.").screenshot("titled");
            module.release("1.0.0").highlight("a").title("Fill an area").text("A.").screenshot("fine");
        });

        assertThat(definition.screenshots()).extracting(ScreenshotDefinition::name).containsExactly("titled",
                "fine");
        assertThat(definition.releases()).extracting(release -> release.version().toString())
                .containsExactly("1.0.0");
        assertThat(definition.releaseNotes().warnings()).containsExactly(
                "The screenshot named is left out: the alternative text is a file name; say in a sentence what the "
                        + "picture shows",
                "The screenshot translated is left out: the alternative text is a file name; say in a sentence what "
                        + "the picture shows",
                "The release 1.1.0 is left out: highlight a: the alternative text of screenshot titled repeats the "
                        + "title; say what the picture shows instead");
    }

    @Test
    @DisplayName("a security entry is an entry, never a highlight")
    void declaresSecurityEntries() {
        final ModuleDefinition definition = definition(module -> module.release("1.0.0")
                .entry(ChangeKind.SECURITY, "private-maps").text("Private maps stay hidden from viewers.")
                .forAdministrators());
        assertThat(definition.releases().getFirst().entries().getFirst().kind()).isEqualTo(ChangeKind.SECURITY);
        assertThat(warnings(module -> module.release("1.0.0").highlight(ChangeKind.SECURITY, "a").title("A")
                .text("A."))).containsExactly("The release 1.0.0 is left out: highlight a: a highlight is NEW or "
                + "IMPROVED, not SECURITY; declare it with entry(...)");
    }

    @Test
    @DisplayName("an owner declares at most 32 screenshots")
    void limitsScreenshots() {
        final ModuleDefinition definition = definition(module -> {
            for (int index = 0; index < 33; index++) {
                module.screenshot("shot-" + index).alt("A shot");
            }
        });

        assertThat(definition.screenshots()).hasSize(32);
        assertThat(definition.releaseNotes().warnings()).containsExactly("The screenshot shot-32 is left out: at "
                + "most 32 screenshots are declared");
    }

    @Test
    @DisplayName("Parison declares its own notes with the same rules, without activities or document types")
    void declaresHostNotes() {
        final ReleaseNotes notes = ReleaseNotes.declare("0.5.0-SNAPSHOT", List.of("de"), spec -> {
            spec.illustration("sign-in");
            spec.release("0.5.0").highlight("providers").title("Sign in with your company account")
                    .title("de", "Mit dem Firmenkonto anmelden").text("Administrators connect a provider.")
                    .illustration("sign-in").forEveryone().opens(ParisonPlace.ACCOUNT).and()
                    .entry(ChangeKind.FIXED, "a").text("A.").forActivities("translate");
            spec.release("0.4.0").entry(ChangeKind.FIXED, "b").text("B.").forAdministrators();
        });

        assertThat(notes.releases()).extracting(release -> release.version().toString()).containsExactly("0.4.0");
        assertThat(notes.warnings()).containsExactly("The release 0.5.0 is left out: entry a: it names the activity "
                + "\"translate\", which Parison does not declare");
        assertThat(notes.illustrations()).extracting(IllustrationDefinition::name).containsExactly("sign-in");
        assertThat(notes.version()).contains(SemanticVersion.parse("0.5.0-SNAPSHOT"));
        assertThat(notes.untranslated()).containsExactly("The release 0.4.0: entry b has no translation for de; "
                + "people in these languages read the owner's own text");

        assertThatThrownBy(() -> ReleaseNotes.declare("0.5", List.of(), spec -> {
        })).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReleaseNotes.declare("0.5.0", List.of(), spec -> spec.illustration("Bad")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("The release notes have "
                        + "problems: The illustration name \"Bad\" is invalid");
    }

    @Test
    @DisplayName("Parison's notes refuse a document type as an audience with a warning")
    void hostNotesHaveNoDocumentTypes() {
        final ReleaseNotes notes = ReleaseNotes.declare("0.5.0", List.of(), spec -> spec.release("0.4.0")
                .entry(ChangeKind.FIXED, "a").text("A.").forDocumentTypes(MAP).opens(MAP));

        assertThat(notes.releases()).isEmpty();
        assertThat(notes.warnings()).containsExactly("The release 0.4.0 is left out: entry a: it names the document "
                + "type acme.maps:map, which belongs to another module; entry a: it names the document type "
                + "acme.maps:map, which belongs to another module");
    }

    @Test
    @DisplayName("the specification is valid only while the declaration runs, and nulls are refused at once")
    void guardsTheSpecification() {
        final AtomicReference<ReleaseSpec> kept = new AtomicReference<>();
        final AtomicReference<ReleaseEntrySpec> entry = new AtomicReference<>();
        final AtomicReference<ScreenshotSpec> shot = new AtomicReference<>();
        definition(module -> {
            kept.set(module.release("1.0.0"));
            entry.set(kept.get().entry(ChangeKind.FIXED, "a").text("A."));
            shot.set(module.screenshot("a").alt("A"));
        });

        assertThatThrownBy(() -> kept.get().on("2026-11-28")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> entry.get().text("B.")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> entry.get().and()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> shot.get().dark()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> definition(module -> module.release(null).on("2026-11-28")))
                .isInstanceOf(NullPointerException.class).hasMessage("version");
        assertThatThrownBy(() -> definition(module -> module.release("1.0.0").entry(null, "a").text("A.")))
                .isInstanceOf(NullPointerException.class).hasMessage("kind");
        assertThatThrownBy(() -> definition(module -> module.release("1.0.0").highlight("a")
                .forActivities("a", null))).isInstanceOf(NullPointerException.class)
                .hasMessage("activityIds element");
        assertThatThrownBy(() -> definition(module -> module.screenshot("a").languages((String[]) null)))
                .isInstanceOf(NullPointerException.class).hasMessage("languageTags");
        assertThatThrownBy(() -> ReleaseNotes.declare("1.0.0", List.of(), null))
                .isInstanceOf(NullPointerException.class).hasMessage("declaration");
    }

    @Test
    @DisplayName("the audience rule: everyone, never viewers otherwise, named activities or types, else the default")
    void decidesWhomAnEntryConcerns() {
        final ReleaseAudience everyone = new ReleaseAudience(List.of(), List.of(), false, true);
        final ReleaseAudience painters = new ReleaseAudience(List.of("paint"), List.of(), true, false);
        final ReleaseAudience maps = new ReleaseAudience(List.of(), List.of("map"), false, false);
        final ReleaseAudience unnamed = new ReleaseAudience(List.of(), List.of(), false, false);
        final ReleaseAudience administrators = new ReleaseAudience(List.of(), List.of(), true, false);
        final ReleaseAudience.Reader viewer = new ReleaseAudience.Reader(Set.of("paint"), Set.of("map"), true, true);
        final ReleaseAudience.Reader painter = new ReleaseAudience.Reader(Set.of("paint"), Set.of(), false, true);
        final ReleaseAudience.Reader mapper = new ReleaseAudience.Reader(Set.of("place"), Set.of("map"), false, true);
        final ReleaseAudience.Reader idle = new ReleaseAudience.Reader(Set.of(), Set.of(), false, true);
        final ReleaseAudience.Reader plain = new ReleaseAudience.Reader(Set.of(), Set.of(), false, false);

        assertThat(everyone.concerns(viewer)).isTrue();
        assertThat(painters.concerns(viewer)).isFalse();
        assertThat(unnamed.concerns(viewer)).isFalse();
        assertThat(painters.concerns(painter)).isTrue();
        assertThat(painters.concerns(mapper)).isFalse();
        assertThat(maps.concerns(mapper)).isTrue();
        assertThat(maps.concerns(painter)).isFalse();
        assertThat(unnamed.concerns(painter)).isTrue();
        assertThat(unnamed.concerns(idle)).isFalse();
        assertThat(unnamed.concerns(plain)).isTrue();
        assertThat(administrators.concerns(painter)).isFalse();
        assertThat(administrators.concerns(plain)).isFalse();
        assertThat(unnamed.unnamed()).isTrue();
        assertThat(administrators.unnamed()).isFalse();
        assertThat(painters).hasToString("ReleaseAudience[activities=[paint], documentTypes=[], administrators]");
        assertThatThrownBy(() -> unnamed.concerns(null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Defines a module with the identity, two activities and the map, plus a declaration.
     *
     * @param declaration the rest of the declaration
     * @return the definition
     */
    @NotNull
    private static ModuleDefinition definition(@NotNull final Consumer<ModuleSpec> declaration) {
        return ModuleDefinition.of(module -> {
            module.id(ID).version("1.2.0").requiresHost("^0.1").displayName("Maps");
            module.document(MAP).data(new DataVersion(1), TestBootstraps.schemas(MAP.typeReference(), 1))
                    .initial(Level::empty);
            module.activity("paint").displayName("Paint maps").areas(MAP);
            module.activity("place").displayName("Place objects");
            declaration.accept(module);
        });
    }

    /**
     * Returns the warnings of a declaration whose module loads.
     *
     * @param declaration the rest of the declaration
     * @return the warnings of its release notes
     */
    @NotNull
    private static List<String> warnings(@NotNull final Consumer<ModuleSpec> declaration) {
        return definition(declaration).releaseNotes().warnings();
    }

    /**
     * A module class to name in the manifest.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Entry implements ParisonModule {

        /**
         * Creates the module.
         */
        Entry() {
        }

        /**
         * Declares nothing; the manifest is built from definitions made elsewhere.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID);
        }
    }
}
