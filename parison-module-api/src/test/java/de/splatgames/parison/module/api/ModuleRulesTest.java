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

package de.splatgames.parison.module.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import de.splatgames.parison.module.api.action.ActionDefinition;
import de.splatgames.parison.module.api.action.ActionProvider;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.action.DocumentText;
import de.splatgames.parison.module.api.action.NewDocument;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.ProjectCheck;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.UniqueKey;
import de.splatgames.parison.module.api.document.write.LettingGo;
import de.splatgames.parison.module.api.document.write.Released;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.view.ExportViewMapper;
import de.splatgames.parison.module.api.format.view.ExportViewRef;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that the declarations of actions, checks, payload codecs and document rules are recorded as given, that
 * {@code null} is refused at once, and that contradicting declarations are reported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleRulesTest {

    /**
     * The id of the modules declared in the tests.
     */
    private static final ModuleId ID = ModuleId.of("acme.notes");

    /**
     * A document type of the test module.
     */
    private static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * An action of the test module.
     */
    private static final ActionRef<Notes, Notes> SORT = ActionRef.of(ID, "lines_sort", 1, Notes.class, Notes.class);

    /**
     * An action that sorts the lines it is given.
     */
    private static final ActionProvider<Notes, Notes> SORTER = call -> new Notes(call.input().lines().stream()
            .sorted().toList());

    /**
     * An export view of the notes type.
     */
    private static final ExportViewRef<Notes, Notes> FLAT = ExportViewRef.of(NOTES, "flat", Notes.class);

    /**
     * A mapper of the flat view.
     */
    private static final ExportViewMapper<Notes, Notes> FLATTEN = (document, context) -> Notes.empty();

    @Test
    @DisplayName("records an action with its title, intent, documents and provider")
    void recordsAction() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module);
            module.action(SORT, SORTER).title("Sort lines").intent(ToolIntent.CHANGE).documents(NOTES);
        });

        assertThat(definition.actions()).hasSize(1);
        final ActionDefinition<Notes, Notes> sort = definition.action(SORT).orElseThrow();
        assertThat(sort.ref()).isEqualTo(SORT);
        assertThat(sort.title()).isEqualTo("Sort lines");
        assertThat(sort.intent()).isEqualTo(ToolIntent.CHANGE);
        assertThat(sort.documents()).containsExactly(NOTES);
        assertThat(sort.provider()).isSameAs(SORTER);
        assertThat(definition.action(ActionRef.of(ID, "other", 1, Notes.class, Notes.class))).isEmpty();
        assertThat(definition.action(ActionRef.of(ID, "lines_sort", 2, Notes.class, Notes.class))).isEmpty();
    }

    @Test
    @DisplayName("reports an action without title or intent, of another module, repeated or on foreign documents")
    void reportsActionProblems() {
        final DocumentType<Notes> foreign = DocumentType.of(ModuleId.of("acme.other"), "notes", Notes.class);
        final List<String> problems = problems(module -> {
            identity(module);
            notes(module);
            assertThat(module.action(SORT, SORTER)).isNotNull();
            module.action(SORT, SORTER).title("Sort").intent(ToolIntent.CHANGE);
            module.action(ActionRef.of(ModuleId.of("acme.other"), "steal", 1, Notes.class, Notes.class), SORTER)
                    .title("Steal").intent(ToolIntent.READ);
            module.action(ActionRef.of(ID, "touch", 1, Notes.class, Notes.class), SORTER).title("Touch")
                    .intent(ToolIntent.CHANGE).documents(foreign);
        });

        assertThat(problems).anySatisfy(problem -> assertThat(problem).contains("title of action acme.notes"
                + ".lines_sort"));
        assertThat(problems).anySatisfy(problem -> assertThat(problem).contains("intent of action acme.notes"
                + ".lines_sort"));
        assertThat(problems).contains("The action acme.notes.lines_sort is declared more than once; declare each "
                + "action once");
        assertThat(problems).anySatisfy(problem -> assertThat(problem).startsWith("The action acme.other.steal "
                + "belongs to module acme.other, not to acme.notes"));
        assertThat(problems).anySatisfy(problem -> assertThat(problem).startsWith("The action acme.notes.touch "
                + "names the document type acme.other:notes of another module"));
    }

    @Test
    @DisplayName("records the type an action makes and whose texts it writes, with the functions that build its input")
    void recordsCreationAndTexts() {
        final ActionRef<Notes, Notes> make = ActionRef.of(ID, "notes_make", 1, Notes.class, Notes.class);
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module);
            module.action(make, SORTER).title("Make notes").intent(ToolIntent.ADD).documents(NOTES)
                    .creates(NOTES, wanted -> new Notes(List.of(wanted.name(), wanted.folder().orElse("top"))));
            module.action(SORT, SORTER).title("Sort lines").intent(ToolIntent.CHANGE).documents(NOTES)
                    .writesTexts(NOTES, (notes, extensions, slot) -> slot.startsWith("n."),
                            text -> new Notes(List.of(text.slot(), text.text(), text.shown())));
        });

        final ActionDefinition<Notes, Notes> maker = definition.action(make).orElseThrow();
        assertThat(maker.creates()).containsOnlyKeys(NOTES);
        assertThat(maker.creates().get(NOTES).apply(new NewDocument("Harbor", Optional.empty())).lines())
                .containsExactly("Harbor", "top");
        assertThat(maker.texts()).isEmpty();
        final ActionDefinition<Notes, Notes> sort = definition.action(SORT).orElseThrow();
        assertThat(sort.texts().get(NOTES).inputFor(new DocumentText("d", "n.1", "Hello", "")).lines())
                .containsExactly("n.1", "Hello", "");
        assertThat(sort.texts().get(NOTES).has(Notes.empty(), Extensions.none(), "n.1")).isTrue();
        assertThat(sort.texts().get(NOTES).has(Notes.empty(), Extensions.none(), "ghost")).isFalse();
        assertThat(sort.creates()).isEmpty();
    }

    @Test
    @DisplayName("reports a creation or text declaration on a type not named, with the wrong intent, or twice")
    void reportsCreationAndTextProblems() {
        final DocumentType<Notes> other = DocumentType.of(ID, "drafts", Notes.class);
        final List<String> problems = problems(module -> {
            identity(module);
            notes(module);
            module.action(ActionRef.of(ID, "a_make", 1, Notes.class, Notes.class), SORTER).title("Make")
                    .intent(ToolIntent.CHANGE).documents(NOTES).creates(NOTES, wanted -> Notes.empty())
                    .creates(other, wanted -> Notes.empty());
            module.action(ActionRef.of(ID, "b_make", 1, Notes.class, Notes.class), SORTER).title("Make too")
                    .intent(ToolIntent.ADD).documents(NOTES).creates(NOTES, wanted -> Notes.empty())
                    .creates(NOTES, wanted -> Notes.empty());
            module.action(ActionRef.of(ID, "c_write", 1, Notes.class, Notes.class), SORTER).title("Write")
                    .intent(ToolIntent.CHANGE).documents(NOTES)
                    .writesTexts(NOTES, (notes, extensions, slot) -> true, text -> Notes.empty());
            module.action(ActionRef.of(ID, "d_write", 1, Notes.class, Notes.class), SORTER).title("Write too")
                    .intent(ToolIntent.CHANGE).documents(NOTES)
                    .writesTexts(NOTES, (notes, extensions, slot) -> true, text -> Notes.empty());
        });

        assertThat(problems).contains(
                "The action acme.notes.a_make declares .creates(...) but has the intent CHANGE; declare "
                        + ".intent(ToolIntent.ADD)",
                "The action acme.notes.a_make declares .creates(acme.notes:drafts, ...) but does not name that type "
                        + "in .documents(...); name it there too",
                "The action acme.notes.b_make declares .creates(acme.notes:notes, ...) more than once; declare it "
                        + "once",
                "The texts of the document type acme.notes:notes are written by both the action acme.notes.c_write "
                        + "and the action acme.notes.d_write; declare .writesTexts(...) on one of them");
    }

    @Test
    @DisplayName("records project checks, watching the module's own types when none are named")
    void recordsProjectChecks() {
        final ProjectCheck all = context -> { };
        final ProjectCheck named = context -> { };
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module);
            module.check(all);
            module.check(named, NOTES);
        });

        assertThat(definition.checks()).hasSize(2);
        assertThat(definition.checks().get(0).check()).isSameAs(all);
        assertThat(definition.checks().get(0).watched()).containsExactly(NOTES);
        assertThat(definition.checks().get(1).check()).isSameAs(named);
        assertThat(definition.checks().get(1).watched()).containsExactly(NOTES);
    }

    @Test
    @DisplayName("reports a check that watches a type twice or a type of a module it does not depend on")
    void reportsProjectCheckProblems() {
        final DocumentType<Notes> foreign = DocumentType.of(ModuleId.of("acme.other"), "notes", Notes.class);
        final List<String> problems = problems(module -> {
            identity(module);
            notes(module);
            module.check(context -> { }, NOTES, NOTES);
            module.check(context -> { }, foreign);
        });

        assertThat(problems).containsExactly(
                "A project check watches the document type acme.notes:notes more than once; name each type once",
                "A project check watches the document type acme.other:notes of module acme.other, which the module "
                        + "does not depend on; declare the dependency with module.dependsOn(...)");
    }

    @Test
    @DisplayName("records a payload codec with its payload type")
    void recordsPayloadCodec() {
        final PayloadType spot = PayloadType.of(ID, "spot");
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.payload(spot, new DataVersion(1), TestBootstraps.schemas(spot.typeReference(), 1), Codecs.STRING);
        });

        assertThat(definition.payloadCodec(spot)).containsSame(Codecs.STRING);
        assertThat(definition.payloadCodec(PayloadType.of(ID, "other"))).isEmpty();
        assertThat(definition.payloads()).hasSize(1);
    }

    @Test
    @DisplayName("records document checks, export views, one per project and unique keys")
    void recordsDocumentRules() {
        final DocumentCheck<Notes> check = (document, context) -> { };
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module).check(check).exportView(FLAT, "1.0", FLATTEN).onePerProject().namedAfterModules()
                    .uniqueKeys("line", Notes::lines);
        });

        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();
        assertThat(notes.checks()).containsExactly(check);
        assertThat(notes.exportViews()).hasSize(1);
        assertThat(notes.exportViews().getFirst().ref()).isEqualTo(FLAT);
        assertThat(notes.exportViews().getFirst().mapper()).isSameAs(FLATTEN);
        assertThat(notes.onePerProject()).isTrue();
        assertThat(notes.namedAfterModules()).isTrue();
        assertThat(notes.uniqueKeys()).hasSize(1);
        assertThat(notes.uniqueKeys().getFirst().name()).isEqualTo("line");
        assertThat(notes.uniqueKeys().getFirst().keys().apply(new Notes(List.of("a", "b")))).containsExactly("a", "b");
    }

    @Test
    @DisplayName("declares no rules for a document type that names none")
    void declaresNoRulesByDefault() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module);
        });

        final DocumentDefinition<Notes> notes = definition.document(NOTES).orElseThrow();
        assertThat(notes.checks()).isEmpty();
        assertThat(notes.exportViews()).isEmpty();
        assertThat(notes.onePerProject()).isFalse();
        assertThat(notes.namedAfterModules()).isFalse();
        assertThat(notes.uniqueKeys()).isEmpty();
        assertThat(definition.actions()).isEmpty();
        assertThat(definition.checks()).isEmpty();
    }

    @Test
    @DisplayName("records what holds a document and how documents let go, each declared once")
    void recordsHoldingAndLettingGo() {
        final ReferenceKind page = ReferenceKind.of(ID, "page", LocalizedText.of("Page"));
        final LettingGo<Notes> rule = (content, leaving) -> Released.of(content);
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module).heldBy(page).letsGo(rule);
        });

        assertThat(definition.document(NOTES).orElseThrow().heldBy()).containsExactly(page);
        assertThat(definition.document(NOTES).orElseThrow().lettingGo()).containsSame(rule);
        assertThat(problems(module -> {
            identity(module);
            notes(module).heldBy(page, page).letsGo(rule).letsGo(rule);
        })).containsExactly(
                "Document type acme.notes:notes declares how it lets go 2 times; declare it once",
                "Document type acme.notes:notes declares more than once that a kind of reference holds it; declare "
                        + "each kind once");
    }

    @Test
    @DisplayName("reports a repeated view or key and a view of another document type")
    void reportsDocumentRuleProblems() {
        final DocumentType<Notes> other = DocumentType.of(ID, "other", Notes.class);
        @SuppressWarnings({"unchecked", "rawtypes"})
        final ExportViewRef<Notes, Notes> foreignView = (ExportViewRef) ExportViewRef.of(other, "flat", Notes.class);
        final List<String> problems = problems(module -> {
            identity(module);
            notes(module).exportView(FLAT, "1.0", FLATTEN).exportView(FLAT, "1.0", FLATTEN)
                    .exportView(foreignView, "1.0", FLATTEN)
                    .uniqueKeys("line", Notes::lines).uniqueKeys("line", Notes::lines);
        });

        assertThat(problems).containsExactly(
                "Document type acme.notes:notes declares the export view flat more than once; declare each view once",
                "Document type acme.notes:notes declares the export view acme.notes:other/flat of another document "
                        + "type; declare a view on the type it belongs to",
                "Document type acme.notes:notes declares the export view flat more than once; declare each view once",
                "Document type acme.notes:notes declares the unique key line more than once; declare each key once");
    }

    @Test
    @DisplayName("records a unique key shared by a group of types, each answering the others")
    void recordsSharedKeys() {
        final DocumentType<Notes> drafts = DocumentType.of(ID, "drafts", Notes.class);
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            notes(module).uniqueKeys("line", Notes::lines, Set.of(drafts));
            typed(module, drafts).uniqueKeys("line", Notes::lines, Set.of(NOTES));
        });

        assertThat(definition.document(NOTES).orElseThrow().uniqueKeys().getFirst().sharedWith())
                .containsExactly(drafts);
        assertThat(definition.document(drafts).orElseThrow().uniqueKeys().getFirst().sharedWith())
                .containsExactly(NOTES);
        assertThat(new UniqueKey<Notes>("line", Notes::lines).sharedWith()).isEmpty();
    }

    @Test
    @DisplayName("reports a key shared with itself, with another module, with an undeclared type or one-sided")
    void reportsSharedKeyProblems() {
        final DocumentType<Notes> drafts = DocumentType.of(ID, "drafts", Notes.class);
        final DocumentType<Notes> later = DocumentType.of(ID, "later", Notes.class);
        final DocumentType<Notes> missing = DocumentType.of(ID, "missing", Notes.class);
        final DocumentType<Notes> foreign = DocumentType.of(ModuleId.of("acme.other"), "notes", Notes.class);
        final List<String> problems = problems(module -> {
            identity(module);
            notes(module).uniqueKeys("line", Notes::lines, Set.of(NOTES, foreign))
                    .uniqueKeys("word", Notes::lines, Set.of(drafts))
                    .uniqueKeys("page", Notes::lines, Set.of(missing))
                    .uniqueKeys("tag", Notes::lines, Set.of(drafts, later));
            typed(module, drafts).uniqueKeys("word", Notes::lines)
                    .uniqueKeys("tag", Notes::lines, Set.of(NOTES, later));
            typed(module, later).uniqueKeys("tag", Notes::lines, Set.of(NOTES));
        });

        assertThat(problems).containsExactlyInAnyOrder(
                "Document type acme.notes:notes shares the unique key line with itself; name only the other types "
                        + "that share it",
                "Document type acme.notes:notes shares the unique key line with acme.other:notes of another module; "
                        + "share keys only within the module",
                "Document type acme.notes:notes shares the unique key word with acme.notes:drafts, which does not "
                        + "share it back with the same types; declare the key under the same name on every type of "
                        + "the group, each sharing it with all the others",
                "Document type acme.notes:notes shares the unique key page with acme.notes:missing, which the module "
                        + "does not declare; declare the type",
                "Document type acme.notes:notes shares the unique key tag with acme.notes:later, which does not share "
                        + "it back with the same types; declare the key under the same name on every type of the "
                        + "group, each sharing it with all the others",
                "Document type acme.notes:drafts shares the unique key tag with acme.notes:later, which does not "
                        + "share it back with the same types; declare the key under the same name on every type of "
                        + "the group, each sharing it with all the others",
                "Document type acme.notes:later shares the unique key tag with acme.notes:notes, which does not share "
                        + "it back with the same types; declare the key under the same name on every type of the "
                        + "group, each sharing it with all the others");
    }

    @Test
    @DisplayName("refuses null in every new declaration at once")
    void refusesNull() {
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.action(null, SORTER).title("Sort")))
                .isInstanceOf(NullPointerException.class).hasMessage("ref");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.action(SORT, null).title("Sort")))
                .isInstanceOf(NullPointerException.class).hasMessage("provider");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.check(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("check");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.payload(PayloadType.of(ID, "spot"),
                new DataVersion(1), TestBootstraps.schemas(PayloadType.of(ID, "spot").typeReference(), 1), null)))
                .isInstanceOf(NullPointerException.class).hasMessage("codec");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> notes(module).check(null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> notes(module).exportView(FLAT, "1.0", null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> notes(module).uniqueKeys("line", null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> notes(module).uniqueKeys("line", Notes::lines, null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> module.action(SORT, SORTER).title(null)))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * Declares a valid module identity.
     *
     * @param module the module specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Notes");
    }

    /**
     * Declares the notes document type with valid data.
     *
     * @param module the module specification
     * @return the type's specification
     */
    @NotNull
    private static DocumentSpec<Notes> notes(@NotNull final ModuleSpec module) {
        return module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * Declares a document type of notes with valid data.
     *
     * @param module the module specification
     * @param type   the type
     * @return the type's specification
     */
    @NotNull
    private static DocumentSpec<Notes> typed(@NotNull final ModuleSpec module,
                                             @NotNull final DocumentType<Notes> type) {
        return module.document(type).data(new DataVersion(1), TestBootstraps.schemas(type.typeReference(), 1))
                .initial(Notes::empty);
    }

    /**
     * Returns the problems of a declaration that has some.
     *
     * @param module the module
     * @return the problems
     * @throws AssertionError if the declaration has no problems
     */
    @NotNull
    private static List<String> problems(@NotNull final ParisonModule module) {
        try {
            ModuleDefinition.of(module);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration has no problems");
    }
}
