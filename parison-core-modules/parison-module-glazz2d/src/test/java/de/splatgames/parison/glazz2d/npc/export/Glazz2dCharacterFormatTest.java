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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.export.ExportedCharacter;
import de.splatgames.parison.npc.api.export.ExportedRef;
import de.splatgames.parison.npc.api.export.ExportedRelation;
import de.splatgames.parison.npc.api.export.ExportedSheet;
import de.splatgames.parison.npc.api.export.ExportedText;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.Direction;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.world.api.condition.Condition;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link Glazz2dCharacterFormat}: the folder it writes is the same, byte for byte, on every export and equals
 * the reviewed golden files, and a character on a rig the engine cannot draw is refused before any file is made.
 *
 * @author Erik Pförtner
 */
final class Glazz2dCharacterFormatTest {

    /**
     * The sheet image of the characters.
     */
    private static final AssetRef SHEET = AssetRef.of(new UUID(0, 7));

    /**
     * Creates the test.
     */
    Glazz2dCharacterFormatTest() {
        // Nothing to set up.
    }

    /**
     * With the Characters module the export is offered on its character export view.
     */
    @Test
    void isOfferedOnTheCharacterView() {
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class)
                .integrate(ModulePresence.of(ModuleTester.of(NpcModule.class).definition()));

        assertThat(outcome.refused()).noneMatch(refusal -> refusal.contains(Glazz2dCharacterFormat.NAME));
        assertThat(outcome.viewFormats()).singleElement().satisfies(contributed -> {
            assertThat(contributed.view()).isEqualTo(NpcApi.EXPORT_VIEW);
            assertThat(contributed.format().name()).isEqualTo(Glazz2dCharacterFormat.NAME);
        });
    }

    /**
     * The folder equals the golden files, and a second export gives the same bytes.
     */
    @Test
    void writesTheGoldenFolder() {
        final RigContent rig = rig(48, 48);
        final FormatContext context = context(rig);
        final FileSet first = new Glazz2dCharacterFormat().write(mira(rig, Optional.empty()), context);
        final FileSet second = new Glazz2dCharacterFormat().write(mira(rig, Optional.empty()), context);

        assertThat(first.paths()).containsExactly("npc.json", "npc.png", "lang/en.json", "lang/ja.json");
        assertThat(first.text("npc.json")).isEqualTo(golden("npc.json"));
        assertThat(first.text("lang/en.json")).isEqualTo(golden("en.json"));
        assertThat(first.text("lang/ja.json")).isEqualTo(golden("ja.json"));
        assertThat(first.bytes("npc.png")).startsWith(0x89, 'P', 'N', 'G');
        assertThat(first).isEqualTo(second);
        for (final String path : first.paths()) {
            assertThat(first.bytes(path)).as(path).isEqualTo(second.bytes(path));
        }
    }

    /**
     * A character on a 32 × 32 rig is refused with a reason that names it and the size and points to the sheet.
     */
    @Test
    void refusesARigOfTheWrongSize() {
        final RigContent rig = rig(32, 32);
        final ExportedCharacter jorin = jorin(rig, Optional.empty());

        assertThatThrownBy(() -> new Glazz2dCharacterFormat().write(jorin, context(rig)))
                .isInstanceOfSatisfying(FormatRefusedException.class, refused -> {
                    final FormatRefusal refusal = refused.refusal();
                    assertThat(refusal.reason().text()).isEqualTo("Glazz2D needs a 48x48 rig; Jorin uses 32x32. "
                            + "Export the readable character sheet instead or change the rig");
                    assertThat(refusal.reason().translations()).containsKeys("de", "ja");
                    assertThat(refusal.reason().translations().get("de")).contains("Jorin", "32x32", "48x48");
                    assertThat(refusal.instead()).contains("sheet");
                });
    }

    /**
     * A variant on a rig of the wrong size refuses the export as well, while the look's own rig fits.
     */
    @Test
    void refusesAVariantOnTheWrongRig() {
        final RigContent fits = rig(48, 48);
        final RigContent small = rig(16, 24);
        final Variant variant = new Variant("0190f1a2-0000-7000-8000-00000000a1b2", "Winter", Condition.ALWAYS, 0, 1,
                new Look.Sheet(new RigRef(DocumentRef.of("small")), SHEET));
        final ExportedCharacter jorin = jorin(Map.of("body", fits, "small", small), Optional.of(variant));
        final FormatContext context = FormatContext.of(Extensions.none(), ProjectDocuments.of(List.of(
                new ProjectDocument<>(NpcApi.RIG, "body", "Body", fits),
                new ProjectDocument<>(NpcApi.RIG, "small", "Small", small))));

        assertThatThrownBy(() -> new Glazz2dCharacterFormat().write(jorin, context))
                .isInstanceOf(FormatRefusedException.class).hasMessageContaining("Jorin uses 16x24");
    }

    /**
     * The character carries its rigs' sizes, so the refusal is known before the export starts and a write without an
     * export context refuses the same way; a character on a fitting rig is not refused.
     */
    @Test
    void refusesFromTheCharacterAlone() {
        final Glazz2dCharacterFormat format = new Glazz2dCharacterFormat();
        final ExportedCharacter small = jorin(rig(32, 32), Optional.empty());

        assertThat(format.refusal(small)).hasValueSatisfying(refusal -> assertThat(refusal.reason().text())
                .contains("Jorin uses 32x32"));
        assertThatThrownBy(() -> format.write(small)).isInstanceOfSatisfying(FormatRefusedException.class,
                refused -> assertThat(refused.refusal()).isEqualTo(format.refusal(small).orElseThrow()));
        assertThat(format.refusal(jorin(rig(48, 48), Optional.empty()))).isEmpty();
        assertThat(format.write(jorin(rig(48, 48), Optional.empty())).paths()).contains("npc.json", "npc.png");
    }

    /**
     * A rig missing from the project has no size to judge before the export, but the sheet cannot be drawn: the write
     * is refused with a reason naming the character, never written as a character the game cannot see.
     */
    @Test
    void refusesWhenTheRigIsMissing() {
        final ExportedCharacter lost = jorin(Map.of(), Optional.empty());

        assertThat(new Glazz2dCharacterFormat().refusal(lost)).isEmpty();
        assertThatThrownBy(() -> new Glazz2dCharacterFormat().write(lost))
                .isInstanceOfSatisfying(FormatRefusedException.class, refused -> {
                    assertThat(refused.refusal().reason().text())
                            .startsWith("Glazz2D cannot draw Jorin: the rig of its look is gone");
                    assertThat(refused.refusal().reason().translations().get("de")).contains("Jorin");
                    assertThat(refused.refusal().reason().translations().get("ja")).contains("Jorin");
                    assertThat(refused.refusal().instead()).contains("sheet");
                });
    }

    /**
     * A part file that cannot be read leaves a hole in the sheet, so the write is refused with a reason naming the
     * character and the file instead of writing a sheet with the part left out; nothing is written.
     */
    @Test
    void refusesWhenAPartFileCannotBeRead() {
        final RigContent rig = rig(48, 48);
        final Appearance appearance = new Appearance(new Look.Sheet(new RigRef(DocumentRef.of("body")), SHEET),
                List.of());
        final ExportedSheet unreadable = ExportedSheet.of(appearance, ref -> Optional.of(rig),
                image -> Optional.empty());
        final ExportedCharacter mira = new ExportedCharacter("c-1", "mira", List.of(), "Mira", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(),
                Optional.of(appearance), unreadable, List.of(), List.of(), List.of(), Optional.empty(),
                Optional.empty(), Map.of(), List.of(), List.of());

        assertThat(new Glazz2dCharacterFormat().refusal(mira)).isEmpty();
        assertThatThrownBy(() -> new Glazz2dCharacterFormat().write(mira, context(rig)))
                .isInstanceOfSatisfying(FormatRefusedException.class, refused -> {
                    assertThat(refused.refusal().reason().text()).startsWith("Glazz2D cannot draw Mira: the part "
                            + "files \"" + SHEET.asset() + "\" cannot be read as images");
                    assertThat(refused.refusal().reason().translations().get("de")).contains(SHEET.asset().toString());
                    assertThat(refused.refusal().instead()).contains("sheet");
                });
    }

    /**
     * A refusal names at most two files and counts the rest, and every reason stays within the length a refusal may
     * have, however long the character's and the files' names are.
     */
    @Test
    void namesAtMostTwoFilesWithinTheLength() {
        final List<AssetRef> files = List.of(AssetRef.of(new UUID(0, 1)), AssetRef.of(new UUID(0, 2)),
                AssetRef.of(new UUID(0, 3)), AssetRef.of(new UUID(0, 4)), AssetRef.of(new UUID(0, 5)));

        final String names = Glazz2dCharacterFormat.fileNames(files, FormatContext.empty());

        assertThat(names).contains(new UUID(0, 2).toString()).doesNotContain(new UUID(0, 3).toString())
                .endsWith("(+3)");
        final FormatRefusal refusal = Glazz2dCharacterFormat.undrawable("M".repeat(80), "the part files " + names
                + " cannot be read as images", "die Teildateien " + names + " lassen sich nicht als Bilder lesen",
                "パーツのファイル " + names + " を画像として読めません");
        assertThat(refusal.reason().text()).hasSizeLessThanOrEqualTo(200).endsWith("…");
        assertThat(refusal.reason().translations().values()).allSatisfy(text -> assertThat(text)
                .hasSizeLessThanOrEqualTo(200));
    }

    /**
     * A character without a look gets no sheet and no appearance.
     */
    @Test
    void writesNoSheetWithoutALook() {
        final ExportedCharacter plain = new ExportedCharacter("c-3", "ghost", List.of(), "Ghost", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(),
                ExportedSheet.none(), List.of(), List.of(), List.of(), Optional.empty(), Optional.empty(), Map.of(),
                List.of(), List.of());

        final FileSet files = new Glazz2dCharacterFormat().write(plain, FormatContext.empty());

        assertThat(files.paths()).containsExactly("npc.json");
        assertThat(files.text("npc.json")).doesNotContain("appearance").contains("\"id\" : \"ghost\"");
    }

    /**
     * Makes Mira, drawn on the given rig.
     *
     * @param rig     the rig
     * @param variant a variant, if any
     * @return the exported character
     */
    @NotNull
    private static ExportedCharacter mira(@NotNull final RigContent rig, @NotNull final Optional<Variant> variant) {
        final ExportedText name = new ExportedText("npc", "mira-name", Optional.of("npc.mira.name"),
                Optional.of("en"), Map.of("en", "Mira", "ja", "ミラ"), Map.of());
        final ExportedText description = new ExportedText("npc", "mira-description",
                Optional.of("npc.mira.description"), Optional.of("en"),
                Map.of("en", "Bakes bread at dawn.", "ja", "夜明けにパンを焼く。"), Map.of());
        final ExportedRelation sister = new ExportedRelation(new ExportedRef("c-2", Optional.of("jorin"),
                Optional.of("Jorin")), "family", Optional.of("Family"), "sister", true, "");
        return character("c-1", "mira", "Mira", Optional.of(name), Optional.of(description), List.of(sister),
                Map.of("body", rig), variant);
    }

    /**
     * Makes Jorin, drawn on the given rig.
     *
     * @param rig     the rig
     * @param variant a variant, if any
     * @return the exported character
     */
    @NotNull
    private static ExportedCharacter jorin(@NotNull final RigContent rig, @NotNull final Optional<Variant> variant) {
        return jorin(Map.of("body", rig), variant);
    }

    /**
     * Makes Jorin, drawn on the rigs the project holds.
     *
     * @param rigs    the project's rigs by document id; {@code body} is the look's
     * @param variant a variant, if any
     * @return the exported character
     */
    @NotNull
    private static ExportedCharacter jorin(@NotNull final Map<String, RigContent> rigs,
                                           @NotNull final Optional<Variant> variant) {
        final ExportedText name = new ExportedText("npc", "jorin-name", Optional.of("npc.jorin.name"),
                Optional.of("en"), Map.of("en", "Jorin"), Map.of());
        return character("c-2", "jorin", "jorin-document", Optional.of(name), Optional.empty(), List.of(), rigs,
                variant);
    }

    /**
     * Makes a character drawn from a sheet image on the rig {@code body}.
     *
     * @param id          the document id
     * @param key         the key
     * @param document    the document name
     * @param name        the name
     * @param description the description
     * @param relations   the relations
     * @param rigs        the project's rigs by document id; {@code body} is the look's
     * @param variant     a variant, if any
     * @return the exported character
     */
    @NotNull
    private static ExportedCharacter character(@NotNull final String id, @NotNull final String key,
                                               @NotNull final String document,
                                               @NotNull final Optional<ExportedText> name,
                                               @NotNull final Optional<ExportedText> description,
                                               @NotNull final List<ExportedRelation> relations,
                                               @NotNull final Map<String, RigContent> rigs,
                                               @NotNull final Optional<Variant> variant) {
        final Appearance appearance = new Appearance(new Look.Sheet(new RigRef(DocumentRef.of("body")), SHEET),
                variant.map(List::of).orElse(List.of()));
        final ExportedSheet sheet = ExportedSheet.of(appearance, ref -> Optional.ofNullable(rigs.get(ref.rig().id())),
                image -> image.equals(SHEET) ? Optional.of(image()) : Optional.empty());
        return new ExportedCharacter(id, key, List.of(), document, Optional.empty(), name, description,
                Optional.of("baker"), Optional.of("Baker"), List.of(), Optional.of(appearance), sheet, List.of(),
                List.of(), relations, Optional.empty(), Optional.empty(), Map.of(), List.of(), List.of());
    }

    /**
     * Makes a context whose project holds the rig {@code body}.
     *
     * @param rig the rig
     * @return the context
     */
    @NotNull
    private static FormatContext context(@NotNull final RigContent rig) {
        return FormatContext.of(Extensions.none(), ProjectDocuments.of(List.of(
                new ProjectDocument<>(NpcApi.RIG, "body", "Body", rig))));
    }

    /**
     * Makes a rig with frames of the given size, two columns and one idle animation.
     *
     * @param width  the frame width
     * @param height the frame height
     * @return the rig
     */
    @NotNull
    private static RigContent rig(final int width, final int height) {
        return new RigContent(width, height, 2, new Foot(width / 2, height - 2, 10, 4),
                List.of(new Direction("down", "Down")),
                List.of(new Animation("idle", "Idle", 0, 2, List.of(100, 100), List.of("down"), true)),
                List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /**
     * Makes a small patterned sheet image, the same on every call.
     *
     * @return the image
     */
    @NotNull
    private static BufferedImage image() {
        final BufferedImage image = new BufferedImage(96, 48, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, (x + y) % 3 == 0 ? 0xFF336699 : 0x00000000);
            }
        }
        return image;
    }

    /**
     * Reads a golden file.
     *
     * @param name its name under {@code export/mira/}
     * @return its text
     */
    @NotNull
    private static String golden(@NotNull final String name) {
        try (InputStream in = Objects.requireNonNull(
                Glazz2dCharacterFormatTest.class.getResourceAsStream("/export/mira/" + name), name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
