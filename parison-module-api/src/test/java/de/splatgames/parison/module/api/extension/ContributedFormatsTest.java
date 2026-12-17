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
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.format.ContributedFormat;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how an integration contributes formats to its target's document types: what is accepted, each refusal and its
 * reason, and the values that describe a target's types and a contributed format.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ContributedFormatsTest {

    /**
     * The contributing module.
     */
    private static final ModuleId NPC = ModuleId.of("acme.npc");

    /**
     * The map editor's map type.
     */
    private static final DocumentType<Board> MAP = DocumentType.of(MapsApi.ID, "map", Board.class);

    /**
     * The map editor with its map type in data version 2 and its own format {@code tiles}.
     */
    private static final ModulePresence MAPS = new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.2.0"), "Maps",
            List.of(MapsApi.SPAWN_KINDS), List.of(new ModulePresence.Document(MAP, new DataVersion(2),
            List.of("tiles"))));

    @Test
    @DisplayName("accepts a format for the target's type in its data version, attributed to the contributor")
    void acceptsAFittingFormat() {
        final Format roster = new Format("roster", ExportShape.file("roster.txt"));

        final IntegrationOutcome outcome = integration(spec -> spec.contributeFormat(MAP, new DataVersion(2), roster))
                .run(NPC, MAPS);

        assertThat(outcome.refused()).isEmpty();
        assertThat(outcome.contributions()).isEmpty();
        assertThat(outcome.formats()).hasSize(1);
        final ContributedFormat<?> accepted = outcome.formats().getFirst();
        assertThat(accepted.type()).isEqualTo(MAP);
        assertThat(accepted.version()).isEqualTo(new DataVersion(2));
        assertThat(accepted.contributor()).isEqualTo(NPC);
        assertThat(accepted.format()).isSameAs(roster);
        assertThat(accepted.id()).isEqualTo("acme.maps/map/roster");
        assertThat(accepted).hasToString("ContributedFormat[acme.maps/map/roster by acme.npc]");
    }

    @Test
    @DisplayName("refuses each format that does not fit the target, with a reason, and keeps the others in order")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void refusesFormatsThatDoNotFit() {
        final DocumentType<Board> foreign = DocumentType.of(ModuleId.of("acme.quests"), "map", Board.class);
        final DocumentType<Board> undeclared = DocumentType.of(MapsApi.ID, "world", Board.class);
        final DocumentType<Object> otherClass = DocumentType.of(MapsApi.ID, "map", Object.class);
        final IntegrationOutcome outcome = integration(spec -> {
            spec.contributeFormat(foreign, new DataVersion(2), new Format("roster", ExportShape.file("r.txt")));
            spec.contributeFormat(undeclared, new DataVersion(2), new Format("roster", ExportShape.file("r.txt")));
            spec.contributeFormat(otherClass, new DataVersion(2), (DocumentFormat) new Format("roster",
                    ExportShape.file("r.txt")));
            spec.contributeFormat(MAP, new DataVersion(1), new Format("roster", ExportShape.file("r.txt")));
            spec.contributeFormat(MAP, new DataVersion(2), new Format("Roster List", ExportShape.file("r.txt")));
            spec.contributeFormat(MAP, new DataVersion(2), new Format("tiles", ExportShape.file("t.txt")));
            spec.contributeFormat(MAP, new DataVersion(2), new Format("roster", ExportShape.file("r.txt")));
            spec.contributeFormat(MAP, new DataVersion(2), new Format("roster", ExportShape.directory()));
        }).run(NPC, MAPS);

        assertThat(outcome.formats()).extracting(ContributedFormat::id).containsExactly("acme.maps/map/roster");
        assertThat(outcome.refused()).containsExactly(
                "The format roster contributed to acme.quests:map was refused: the type belongs to acme.quests, not "
                        + "to acme.maps, the module this integration talks to",
                "The format roster contributed to acme.maps:world was refused: Maps 1.2.0 declares no document type "
                        + "acme.maps:world",
                "The format roster contributed to acme.maps:map was refused: it names the content class "
                        + "java.lang.Object from another class loader or version than acme.maps declares; depend on "
                        + "the API of acme.maps with provided scope instead of bundling it",
                "The format roster contributed to acme.maps:map was refused: it was written for data version 1 of "
                        + "acme.maps:map, but Maps 1.2.0 keeps its documents in version 2; update acme.npc to a "
                        + "version built for it",
                "The format Roster List contributed to acme.maps:map was refused: Format \"Roster List\" of document "
                        + "type acme.maps:map has an invalid name; use lower-case letters a-z, digits and single inner "
                        + "hyphens, starting with a letter",
                "The format tiles contributed to acme.maps:map was refused: Maps has a format tiles of its own for "
                        + "acme.maps:map; give the contributed format another name",
                "The format roster contributed to acme.maps:map was refused: the integration contributes a format "
                        + "roster to acme.maps:map twice");
    }

    @Test
    @DisplayName("refuses a format whose recognition does not fit its shape, and one that throws while checked")
    void refusesFormatsThatFailTheirChecks() {
        final Format directoryRecognizer = new DirectoryRecognizer();
        final Format throwing = new ThrowingShape();

        final IntegrationOutcome outcome = integration(spec -> {
            spec.contributeFormat(MAP, new DataVersion(2), directoryRecognizer);
            spec.contributeFormat(MAP, new DataVersion(2), throwing);
        }).run(NPC, MAPS);

        assertThat(outcome.formats()).isEmpty();
        assertThat(outcome.refused()).containsExactly(
                "The format roster contributed to acme.maps:map was refused: Format roster of document type "
                        + "acme.maps:map writes one file but recognizes directories; use FileRecognition.extensions"
                        + "(...) for a one-file format",
                "The format contributed to acme.maps:map was refused: it failed while it was checked: "
                        + "java.lang.IllegalStateException: no shape");
    }

    @Test
    @DisplayName("keeps what a format said when contributed, and refuses one that fails while it is described")
    void snapshotsWhatDescribesAFormat() {
        final Format roster = new Format("roster", ExportShape.file("roster.txt"));
        final ContributedFormat<Board> contributed = ContributedFormat.of(MAP, new DataVersion(2), NPC, roster);

        assertThat(contributed.name()).isEqualTo("roster");
        assertThat(contributed.displayName().text()).isEqualTo("Format roster");
        assertThat(contributed.description()).isEmpty();
        assertThat(contributed.shape()).isEqualTo(ExportShape.file("roster.txt"));
        assertThat(contributed.recognition()).isEmpty();
        assertThat(contributed.canRead()).isFalse();
        assertThatThrownBy(() -> ContributedFormat.of(MAP, new DataVersion(2), NPC, new NoDescription()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The format contributed by acme.npc to acme.maps:map failed while it was described: "
                        + "java.lang.NullPointerException: the format's description()");
    }

    @Test
    @DisplayName("rejects nulls right away and a format contributed after define returned")
    void guardsTheSpecification() {
        final AtomicReference<IntegrationSpec> kept = new AtomicReference<>();
        integration(kept::set).run(NPC, MAPS);
        final Format roster = new Format("roster", ExportShape.file("roster.txt"));

        assertThatThrownBy(() -> kept.get().contributeFormat(MAP, new DataVersion(2), roster))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The integration specification is only valid during define(IntegrationSpec); do not "
                        + "keep it");
        assertThatThrownBy(() -> kept.get().contributeFormat(null, new DataVersion(2), roster))
                .isInstanceOf(NullPointerException.class).hasMessage("type");
        assertThatThrownBy(() -> kept.get().contributeFormat(MAP, null, roster))
                .isInstanceOf(NullPointerException.class).hasMessage("version");
        assertThatThrownBy(() -> kept.get().contributeFormat(MAP, new DataVersion(2), null))
                .isInstanceOf(NullPointerException.class).hasMessage("format");
    }

    @Test
    @DisplayName("a failed outcome holds no formats either")
    void validatesOutcomes() {
        final ContributedFormat<Board> format = ContributedFormat.of(MAP, new DataVersion(2), NPC,
                new Format("roster", ExportShape.file("roster.txt")));

        assertThatThrownBy(() -> new IntegrationOutcome(List.of(), List.of(), Optional.of("failed"),
                List.of(format)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A failed integration has neither contributions nor refusals");
        assertThat(new IntegrationOutcome(List.of(), List.of(), Optional.empty()).formats()).isEmpty();
    }

    @Test
    @DisplayName("a contributed format is never the type owner's own")
    void contributedFormatsBelongToAnotherModule() {
        final Format roster = new Format("roster", ExportShape.file("roster.txt"));

        assertThatThrownBy(() -> ContributedFormat.of(MAP, new DataVersion(2), MapsApi.ID, roster))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The module acme.maps owns acme.maps:map; declare its formats with "
                        + "document(...).format(...) instead of contributing them");
        assertThatThrownBy(() -> ContributedFormat.of(MAP, new DataVersion(2), NPC, null))
                .isInstanceOf(NullPointerException.class).hasMessage("format");
    }

    @Test
    @DisplayName("a target's presence lists its document types with their versions and formats, and checks them")
    void presenceListsDocumentTypes() {
        final ModuleDefinition maps = ModuleDefinition.of(module -> module.id(MapsApi.ID).version("1.2.0")
                .requiresHost("^0.1").displayName("Maps").document(MAP).data(new DataVersion(2), new BoardData())
                .initial(() -> new Board("")).format(new Format("tiles", ExportShape.file("tiles.txt"))));

        final ModulePresence presence = ModulePresence.of(maps);

        assertThat(presence.documents()).containsExactly(new ModulePresence.Document(MAP, new DataVersion(2),
                List.of("tiles")));
        assertThat(presence.document("map")).map(ModulePresence.Document::version).contains(new DataVersion(2));
        assertThat(presence.document("world")).isEmpty();
        assertThat(new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.0.0"), "Maps", List.of()).documents())
                .isEmpty();
        assertThatThrownBy(() -> new ModulePresence(NPC, SemanticVersion.parse("1.0.0"), "NPC", List.of(),
                List.of(new ModulePresence.Document(MAP, new DataVersion(1), List.of()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The document type acme.maps:map belongs to acme.maps, not to acme.npc");
        assertThatThrownBy(() -> new ModulePresence(MapsApi.ID, SemanticVersion.parse("1.0.0"), "Maps", List.of(),
                List.of(new ModulePresence.Document(MAP, new DataVersion(1), List.of()),
                        new ModulePresence.Document(MAP, new DataVersion(1), List.of()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The document type acme.maps:map is listed twice");
    }

    @Test
    @DisplayName("checks a lone format the way a module's own formats are checked")
    void checksALoneFormat() {
        assertThat(ModuleDefinition.formatProblems(new Format("roster", ExportShape.file("roster.txt")), MAP))
                .isEmpty();
        assertThat(ModuleDefinition.formatProblems(new BlankName(), MAP))
                .containsExactly("Format roster of document type acme.maps:map has a blank display name");
        assertThatThrownBy(() -> ModuleDefinition.formatProblems(null, MAP))
                .isInstanceOf(NullPointerException.class).hasMessage("format");
    }

    /**
     * Returns the definition of an integration with the map editor that runs the given code as its define.
     *
     * @param define the body of the integration's define
     * @return the definition
     */
    @NotNull
    private static IntegrationDefinition integration(@NotNull final ModuleIntegration define) {
        return IntegrationDefinition.of(MapsApi.ID, () -> define);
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
     * The data versions of {@link Board}: one schema per version up to 2, no fixes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BoardData implements de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        BoardData() {
        }

        /**
         * Registers a schema for versions 1 and 2.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(
                @NotNull final de.splatgames.aether.datafixers.api.schema.SchemaRegistry schemas) {
            schemas.register(new de.splatgames.aether.datafixers.api.schema.Schema(new DataVersion(1),
                    new de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry()));
            schemas.register(new de.splatgames.aether.datafixers.api.schema.Schema(new DataVersion(2),
                    new de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final de.splatgames.aether.datafixers.api.fix.FixRegistrar fixes) {
        }
    }

    /**
     * A format of maps with a given name and shape that writes the map's name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static class Format implements DocumentFormat<Board> {

        /**
         * The format's name.
         */
        @NotNull
        private final String name;

        /**
         * The shape.
         */
        @NotNull
        private final ExportShape shape;

        /**
         * Creates the format.
         *
         * @param name  the name
         * @param shape the shape
         */
        Format(@NotNull final String name, @NotNull final ExportShape shape) {
            this.name = name;
            this.shape = shape;
        }

        /**
         * Returns the name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns the display name.
         *
         * @return the name, capitalized by nothing
         */
        @NotNull
        @Override
        public String displayName() {
            return "Format " + this.name;
        }

        /**
         * Returns the shape.
         *
         * @return the shape
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return this.shape;
        }

        /**
         * Writes the map's name into the shape's file, or into {@code map.txt} for a directory.
         *
         * @param content the map
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final Board content) {
            return FileSet.builder().text(this.shape.path().orElse("map.txt"), content.name()).build();
        }
    }

    /**
     * A one-file format that recognizes directories, which it cannot read back.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DirectoryRecognizer extends Format {

        /**
         * Creates the format {@code roster}.
         */
        DirectoryRecognizer() {
            super("roster", ExportShape.file("roster.txt"));
        }

        /**
         * Recognizes directories of text files.
         *
         * @return the recognition
         */
        @NotNull
        @Override
        public Optional<FileRecognition> recognition() {
            return Optional.of(FileRecognition.directoryOf(path -> path.endsWith(".txt")));
        }

        /**
         * Claims to read.
         *
         * @return {@code true}
         */
        @Override
        public boolean canRead() {
            return true;
        }
    }

    /**
     * A format that fails when asked for its shape.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingShape extends Format {

        /**
         * Creates the format {@code broken}.
         */
        ThrowingShape() {
            super("broken", ExportShape.file("broken.txt"));
        }

        /**
         * Fails.
         *
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public ExportShape shape() {
            throw new IllegalStateException("no shape");
        }
    }

    /**
     * A format whose description is {@code null}, against its contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NoDescription extends Format {

        /**
         * Creates the format {@code roster}.
         */
        NoDescription() {
            super("roster", ExportShape.file("roster.txt"));
        }

        /**
         * Returns {@code null}.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        @SuppressWarnings("NullableOptional")
        public Optional<String> description() {
            return null;
        }
    }

    /**
     * A format with a blank display name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlankName extends Format {

        /**
         * Creates the format {@code roster}.
         */
        BlankName() {
            super("roster", ExportShape.directory());
        }

        /**
         * Returns a blank name.
         *
         * @return a space
         */
        @NotNull
        @Override
        public String displayName() {
            return " ";
        }
    }
}
