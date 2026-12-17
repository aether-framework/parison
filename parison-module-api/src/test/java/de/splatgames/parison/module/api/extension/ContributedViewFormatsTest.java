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

package de.splatgames.parison.module.api.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.view.ContributedViewFormat;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.format.view.ViewFormat;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.module.api.version.VersionRange;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that an integration contributes formats for the export views of its target, and which it refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedViewFormatsTest {

    /**
     * The contributing module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * The target's document type.
     */
    private static final DocumentType<Board> MAP = DocumentType.of(MapsApi.ID, "map", Board.class);

    /**
     * An export view of the target's type.
     */
    private static final ExportViewRef<Board, Flat> FLAT = ExportViewRef.of(MAP, "flat", Flat.class);

    /**
     * The target as the integration sees it.
     */
    private static final ModulePresence MAPS = new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.2.0"), "Maps",
            List.of(), List.of(new ModulePresence.Document(MAP, new DataVersion(2), List.of("tiles"),
            List.of(new ModulePresence.View(FLAT, SemanticVersion.of(1, 2, 0))))));

    @Test
    @DisplayName("accepts a format for an export view of the target, attributed to the contributor")
    void acceptsViewFormat() {
        final FlatFormat format = new FlatFormat("roster");

        final IntegrationOutcome outcome = IntegrationDefinition.of(MapsApi.ID,
                () -> spec -> spec.contributeViewFormat(FLAT, "^1", format)).run(NPC, MAPS);

        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.viewFormats()).hasSize(1);
        final ContributedViewFormat<?> accepted = outcome.viewFormats().getFirst();
        assertThat(accepted.contributor()).isEqualTo(NPC);
        assertThat(accepted.view()).isEqualTo(FLAT);
        assertThat(accepted.range()).isEqualTo(VersionRange.parse("^1"));
        assertThat(accepted.format()).isSameAs(format);
        assertThat(format.canRead()).isFalse();
    }

    @Test
    @DisplayName("refuses a view of another module or an undeclared type, a bad name and a repeated format")
    void refusesViewFormatsThatDoNotFit() {
        final ExportViewRef<Board, Flat> foreign = ExportViewRef.of(DocumentType.of(ModuleId.of("acme.quests"), "map",
                Board.class), "flat", Flat.class);
        final ExportViewRef<Board, Flat> undeclared = ExportViewRef.of(DocumentType.of(MapsApi.ID, "world",
                Board.class), "flat", Flat.class);

        final IntegrationOutcome outcome = IntegrationDefinition.of(MapsApi.ID, () -> spec -> {
            spec.contributeViewFormat(foreign, "^1", new FlatFormat("roster"));
            spec.contributeViewFormat(undeclared, "^1", new FlatFormat("roster"));
            spec.contributeViewFormat(FLAT, "^1", new FlatFormat("Roster List"));
            spec.contributeViewFormat(FLAT, "^1", new FlatFormat("roster"));
            spec.contributeViewFormat(FLAT, "^1", new FlatFormat("roster"));
        }).run(NPC, MAPS);

        assertThat(outcome.viewFormats()).hasSize(1);
        assertThat(outcome.refused()).hasSize(4);
        assertThat(outcome.refused().get(0)).isEqualTo("The format roster contributed to the export view "
                + "acme.quests:map/flat was refused: the view belongs to acme.quests, not to acme.maps, the module "
                + "this integration talks to");
        assertThat(outcome.refused().get(1)).isEqualTo("The format roster contributed to the export view "
                + "acme.maps:world/flat was refused: Maps 1.2.0 declares no document type acme.maps:world");
        assertThat(outcome.refused().get(2)).startsWith("The format Roster List contributed to the export view "
                + "acme.maps:map/flat was refused: ");
        assertThat(outcome.refused().get(3)).isEqualTo("The format roster contributed to the export view "
                + "acme.maps:map/flat was refused: the integration contributes it twice");
    }

    @Test
    @DisplayName("takes a format whose range holds the view's version, and refuses an undeclared view, a range that "
            + "misses the version or is no range, and a name of the target's own formats")
    void checksRangeAndDeclaredView() {
        final ExportViewRef<Board, Flat> undeclared = ExportViewRef.of(MAP, "tall", Flat.class);
        final ExportViewRef<Board, Flat> otherMajor = ExportViewRef.of(MAP, "flat", 2, Flat.class);

        final IntegrationOutcome outcome = IntegrationDefinition.of(MapsApi.ID, () -> spec -> {
            spec.contributeViewFormat(FLAT, "^1.2", new FlatFormat("exact"));
            spec.contributeViewFormat(FLAT, "^1.3", new FlatFormat("newer"));
            spec.contributeViewFormat(FLAT, "^2", new FlatFormat("next"));
            spec.contributeViewFormat(FLAT, "one", new FlatFormat("vague"));
            spec.contributeViewFormat(undeclared, "^1", new FlatFormat("tall"));
            spec.contributeViewFormat(otherMajor, "^2", new FlatFormat("second"));
            spec.contributeViewFormat(FLAT, "^1", new FlatFormat("tiles"));
        }).run(NPC, MAPS);

        assertThat(outcome.viewFormats()).extracting(format -> format.format().name()).containsExactly("exact");
        assertThat(outcome.refused()).containsExactly(
                "The format newer contributed to the export view acme.maps:map/flat was refused: Maps 1.2.0 offers "
                        + "the view in version 1.2.0, outside the range ^1.3 the format was written for",
                "The format next contributed to the export view acme.maps:map/flat was refused: Maps 1.2.0 offers "
                        + "the view in version 1.2.0, outside the range ^2 the format was written for",
                "The format vague contributed to the export view acme.maps:map/flat was refused: \"one\" is not a "
                        + "range of view versions; write ^<major> or ^<major>.<minor>, for example ^1",
                "The format tall contributed to the export view acme.maps:map/tall was refused: Maps 1.2.0 declares "
                        + "no export view acme.maps:map/tall",
                "The format second contributed to the export view acme.maps:map/flat was refused: Maps 1.2.0 "
                        + "declares the export view acme.maps:map/flat in major 1, not 2",
                "The format tiles contributed to the export view acme.maps:map/flat was refused: Maps 1.2.0 has a "
                        + "format tiles for acme.maps:map already; give the contributed format another name");
    }

    @Test
    @DisplayName("refuses null at once and a specification kept past its definition")
    void refusesNullAndKeptSpecification() {
        final AtomicReference<IntegrationSpec> kept = new AtomicReference<>();
        final IntegrationOutcome outcome = IntegrationDefinition.of(MapsApi.ID, () -> spec -> {
            kept.set(spec);
            spec.contributeViewFormat(null, "^1", new FlatFormat("roster"));
        }).run(NPC, MAPS);

        assertThat(outcome.failure()).hasValueSatisfying(failure -> assertThat(failure).contains("view"));
        assertThatThrownBy(() -> kept.get().contributeViewFormat(FLAT, "^1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("format");
        assertThatThrownBy(() -> kept.get().contributeViewFormat(FLAT, "^1", new FlatFormat("roster")))
                .isInstanceOf(IllegalStateException.class);
    }

    /**
     * The content of the map type in these tests.
     *
     * @param name the map's name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Board(@NotNull String name) {
    }

    /**
     * The export view of a map in these tests.
     *
     * @param names the names it lists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Flat(@NotNull List<String> names) {
    }

    /**
     * A format of the flat view.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FlatFormat implements ViewFormat<Flat> {

        /**
         * The format's name.
         */
        @NotNull
        private final String name;

        /**
         * Creates the format.
         *
         * @param name the format's name
         */
        FlatFormat(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Returns the format's name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns the name people see.
         *
         * @return the display name
         */
        @NotNull
        @Override
        public String displayName() {
            return "Flat " + this.name;
        }

        /**
         * Returns the shape of the export.
         *
         * @return one file
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return ExportShape.file("roster.txt");
        }

        /**
         * Writes the names one per line.
         *
         * @param content the view
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Flat content) {
            return FileSet.builder().text("roster.txt", String.join("\n", content.names())).build();
        }
    }
}
