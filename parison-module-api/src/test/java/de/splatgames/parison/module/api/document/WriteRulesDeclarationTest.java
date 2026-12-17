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

package de.splatgames.parison.module.api.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.document.write.ProjectGuard;
import de.splatgames.parison.module.api.document.write.RowVisibility;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the declaration of the write rules of a document type: the edit guard, the write delegate and the row
 * visibility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WriteRulesDeclarationTest {

    /**
     * The module of the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * The document type of the tests.
     */
    private static final DocumentType<Notes> SHEET = DocumentType.of(ID, "sheet", Notes.class);

    /**
     * A type stored in parts.
     */
    private static final DocumentType<Plot> PLOT = DocumentType.of(ID, "plot", Plot.class);

    /**
     * A visibility that hides nothing.
     */
    private static final RowVisibility<Notes> OPEN = new Open();

    @Test
    @DisplayName("a type without write rules has none, and a type that declares them hands them out")
    void declared() {
        final ModuleDefinition plain = ModuleDefinition.of(module -> {
            identity(module);
            sheet(module);
        });
        final DocumentDefinition<Notes> none = plain.document(SHEET).orElseThrow();
        assertThat(none.guard()).isEmpty();
        assertThat(none.writeDelegate()).isEmpty();
        assertThat(none.rowVisibility()).isEmpty();
        assertThat(none.ownerFollower()).isEmpty();

        final ModuleDefinition ruled = ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).guard((before, after, source) -> after.lines().isEmpty() ? "Keep a line." : null)
                    .writesGovernedBy((content, place) -> Optional.of(DocumentRef.of("owner")))
                    .rowsVisible(OPEN)
                    .followsOwners((content, change) -> change.concerns(DocumentRef.of("owner"))
                            ? new Notes(List.of(change.fate().name())) : content);
        });
        final DocumentDefinition<Notes> sheet = ruled.document(SHEET).orElseThrow();
        assertThat(sheet.guard().orElseThrow().refusal(new GuardedEdit<>(DocumentRef.of("d"), new Notes(List.of("a")),
                Notes.empty(), EditSource.direct(), ProjectDocuments.none()))).isEqualTo("Keep a line.");
        assertThat(sheet.writeDelegate().orElseThrow().governedBy(Notes.empty(), DocumentPath.ROOT))
                .hasValue(DocumentRef.of("owner"));
        assertThat(sheet.rowVisibility()).containsSame(OPEN);
        assertThat(sheet.ownerFollower().orElseThrow().follow(Notes.empty(), new OwnerChange(
                Set.of(DocumentRef.of("owner")), OwnerChange.Fate.TRASHED)).lines()).containsExactly("TRASHED");
        assertThat(sheet.ownerFollower().orElseThrow().follow(Notes.empty(), new OwnerChange(
                Set.of(DocumentRef.of("else")), OwnerChange.Fate.REMOVED))).isEqualTo(Notes.empty());
        assertThatThrownBy(() -> new OwnerChange(Set.of(), OwnerChange.Fate.RESTORED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a project guard is handed the changed document and the project the writer reads")
    void projectGuard() {
        final ModuleDefinition ruled = ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).guard(edit -> edit.documents().documents(SHEET).stream()
                    .filter(other -> !other.id().equals(edit.document().id()))
                    .anyMatch(other -> other.content().lines().equals(edit.after().lines()))
                    ? "Another sheet holds these lines. Nothing was changed." : null);
        });
        final ProjectGuard<Notes> guard = ruled.document(SHEET).orElseThrow().guard().orElseThrow();
        final ProjectDocuments project = ProjectDocuments.of(List.of(
                new ProjectDocument<>(SHEET, "a", "A", new Notes(List.of("x"))),
                new ProjectDocument<>(SHEET, "b", "B", new Notes(List.of("y")))));

        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a"), new Notes(List.of("x")),
                new Notes(List.of("y")), EditSource.direct(), project)))
                .isEqualTo("Another sheet holds these lines. Nothing was changed.");
        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a"), new Notes(List.of("y")),
                new Notes(List.of("x")), EditSource.direct(), project))).isNull();
        assertThat(guard.refusal(new GuardedEdit<>(DocumentRef.of("a"), new Notes(List.of("x")),
                new Notes(List.of("y")), EditSource.direct(), ProjectDocuments.none()))).isNull();
    }

    @Test
    @DisplayName("each write rule is declared at most once")
    void declaredOnce() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).guard((before, after, source) -> null).guard((before, after, source) -> null);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("declares an edit guard 2 times");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).guard((before, after, source) -> null).guard(edit -> null);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("declares an edit guard 2 times");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).writesGovernedBy((content, place) -> Optional.empty())
                    .writesGovernedBy((content, place) -> Optional.empty());
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("declares a write delegate 2 times");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).rowsVisible(OPEN).rowsVisible(OPEN);
        })).isInstanceOf(ModuleDefinitionException.class)
                .hasMessageContaining("declares its row visibility 2 times");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).followsOwners((content, change) -> content).followsOwners((content, change) -> content);
        })).isInstanceOf(ModuleDefinitionException.class)
                .hasMessageContaining("declares a follower of owners 2 times");
    }

    @Test
    @DisplayName("a follower of content is kept, declared once, and reads an owner only as the type it knows")
    void followsContent() {
        final ContentFollower<Notes, Count> follower = new LineCounter();
        final DocumentDefinition<Notes> sheet = ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).followsContent(follower);
        }).document(SHEET).orElseThrow();
        assertThat(sheet.contentFollower()).containsSame(follower);
        assertThat(sheet.ownerFollower()).isEmpty();
        assertThat(follower.part(StoredDocument.of(DocumentRef.of("a"), SHEET, new Notes(List.of("x", "y"))),
                Extensions.none())).hasValue(new Count(2));
        assertThat(StoredDocument.of(DocumentRef.of("a"), SHEET, Notes.empty()).content(PLOT)).isEmpty();
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).followsContent(follower).followsContent(follower);
        })).isInstanceOf(ModuleDefinitionException.class)
                .hasMessageContaining("declares a follower of content 2 times");
    }

    /**
     * Notes how many lines a sheet has.
     */
    private static final class LineCounter implements ContentFollower<Notes, Count> {

        /**
         * Counts the lines of a sheet.
         *
         * @param owner      the owner
         * @param extensions unused
         * @return the count, or empty if the owner is no sheet
         */
        @NotNull
        @Override
        public Optional<Count> part(@NotNull final StoredDocument owner, @NotNull final Extensions extensions) {
            return owner.content(SHEET).map(sheet -> new Count(sheet.lines().size()));
        }

        /**
         * Notes how many lines the owner has.
         *
         * @param content the notes
         * @param owner   the owner
         * @param part    its count
         * @return the notes to store
         */
        @NotNull
        @Override
        public Notes follow(@NotNull final Notes content, @NotNull final DocumentRef owner,
                            @NotNull final Count part) {
            return new Notes(List.of(owner.id() + " " + part.lines()));
        }
    }

    /**
     * What the follower of the test looks at.
     *
     * @param lines how many lines an owner has
     */
    private record Count(int lines) {
    }

    @Test
    @DisplayName("a type declares at most one finder of references, and one stored in parts may declare it as well")
    void findsReferences() {
        final ReferenceFinder finder = (part, content, extensions) -> List.of();
        assertThat(ModuleDefinition.of(module -> {
            identity(module);
            sheet(module);
        }).document(SHEET).orElseThrow().referenceFinder()).isEmpty();
        assertThat(ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).findsReferences(finder);
        }).document(SHEET).orElseThrow().referenceFinder()).containsSame(finder);
        assertThat(ModuleDefinition.of(module -> {
            identity(module);
            module.document(PLOT).data(new DataVersion(1), TestBootstraps.schemas(PLOT.typeReference(), 1))
                    .initial(() -> new Plot(new Plot.Head(64, 48), new Grid(), new ObjectSet<>()))
                    .parts(Plot.PARTS).findsReferences(finder);
        }).document(PLOT).orElseThrow().referenceFinder()).containsSame(finder);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            sheet(module).findsReferences(finder).findsReferences(finder);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("2 times");
    }

    @Test
    @DisplayName("a type stored in parts declares no write rule, since it is never written whole")
    void notForParts() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            module.document(PLOT).data(new DataVersion(1), TestBootstraps.schemas(PLOT.typeReference(), 1))
                    .initial(() -> new Plot(new Plot.Head(64, 48), new Grid(), new ObjectSet<>()))
                    .parts(Plot.PARTS)
                    .guard((before, after, source) -> null);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("plot");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            identity(module);
            module.document(PLOT).data(new DataVersion(1), TestBootstraps.schemas(PLOT.typeReference(), 1))
                    .initial(() -> new Plot(new Plot.Head(64, 48), new Grid(), new ObjectSet<>()))
                    .parts(Plot.PARTS)
                    .followsOwners((content, change) -> content);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("plot");
    }

    @Test
    @DisplayName("an edit source names the module of the change, or none for a direct write")
    void editSource() {
        assertThat(EditSource.direct().module()).isEmpty();
        assertThat(EditSource.of(ID).is(ID)).isTrue();
        assertThat(EditSource.of(ID).is(ModuleId.of("other.module"))).isFalse();
        assertThat(EditSource.direct().is(ID)).isFalse();
        assertThat(EditSource.of(ID)).isEqualTo(EditSource.of(ID)).hasSameHashCodeAs(EditSource.of(ID));
        assertThat(EditSource.of(ID)).isNotEqualTo(EditSource.direct());
    }

    /**
     * Declares the module's identity.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
    }

    /**
     * Declares the sheet document type.
     *
     * @param module the specification
     * @return the specification of the type
     */
    @NotNull
    private static DocumentSpec<Notes> sheet(@NotNull final ModuleSpec module) {
        return module.document(SHEET).data(new DataVersion(1), TestBootstraps.schemas(SHEET.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * A row visibility that hides nothing.
     */
    private static final class Open implements RowVisibility<Notes> {

        /**
         * Creates the visibility.
         */
        Open() {
        }

        /**
         * Governs no place.
         *
         * @param content the notes
         * @param place   the place
         * @return empty
         */
        @NotNull
        @Override
        public Optional<DocumentRef> governedBy(@NotNull final Notes content, @NotNull final DocumentPath place) {
            return Optional.empty();
        }

        /**
         * Shows everything.
         *
         * @param content the notes
         * @param mayRead ignored
         * @return {@code content}
         */
        @NotNull
        @Override
        public Notes shown(@NotNull final Notes content, @NotNull final Predicate<DocumentRef> mayRead) {
            return content;
        }

        /**
         * Keeps what was written.
         *
         * @param stored  ignored
         * @param written the written notes
         * @param mayRead ignored
         * @return {@code written}
         */
        @NotNull
        @Override
        public Notes kept(@NotNull final Notes stored, @NotNull final Notes written,
                          @NotNull final Predicate<DocumentRef> mayRead) {
            return written;
        }
    }
}
