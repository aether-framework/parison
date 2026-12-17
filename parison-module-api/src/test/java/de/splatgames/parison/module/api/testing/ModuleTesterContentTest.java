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
package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.fixture.TestBootstraps;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.prompt.PromptMessage;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.resource.ResourceRef;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import de.splatgames.parison.module.api.tool.ToolCaller;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the test kit's runs of prompts, resources and scope resolvers: rendering from a client's text, completers,
 * reads by address, and the checks that catch a resource that shows a document its caller can no longer read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleTesterContentTest {

    /**
     * The fixture module's id.
     */
    static final ModuleId ID = ModuleId.of("test.shelf");

    /**
     * The fixture document type.
     */
    static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * The scope the fixture declares.
     */
    static final ScopeRef LINE = ScopeRef.of(ID, "line");

    /**
     * A prompt with a completer.
     */
    static final PromptRef<Review> REVIEW = PromptRef.of(ID, "review", 1, Review.class);

    /**
     * A prompt whose completer suggests too much and whose provider attaches another project's resource.
     */
    static final PromptRef<Review> CARELESS = PromptRef.of(ID, "careless", 1, Review.class);

    /**
     * A prompt that returns {@code null}.
     */
    static final PromptRef<Review> SILENT = PromptRef.of(ID, "silent", 1, Review.class);

    /**
     * Resources that read only through the call.
     */
    static final ResourceRef TEXT = ResourceRef.of(ID, "text", "notes/{notes}.txt", "text/plain");

    /**
     * Resources that keep what they read.
     */
    static final ResourceRef CACHED = ResourceRef.of(ID, "cached", "cached/{notes}.txt", "text/plain");

    /**
     * Resources that list addresses that are not theirs.
     */
    static final ResourceRef STRAY = ResourceRef.of(ID, "stray", "stray/{notes}.txt", "text/plain");

    /**
     * The first fixture document.
     */
    private static final ProjectDocument<Notes> FIRST = new ProjectDocument<>(NOTES, "n1", "First",
            new Notes(List.of("one")));

    /**
     * The second fixture document.
     */
    private static final ProjectDocument<Notes> SECOND = new ProjectDocument<>(NOTES, "n2", "Second",
            new Notes(List.of("two")));

    @Test
    @DisplayName("renders a prompt from a client's text and refuses what the server refuses")
    void rendersFromText() throws ToolFailure {
        final PromptRun<Review> review = ModuleTester.of(ShelfModule.class).prompt(REVIEW).documents(FIRST)
                .project("p1").caller(new ToolCaller("Aiko", "Claude"));

        assertThat(review.render(Map.of("notes", "n1")).messages()).containsExactly(
                new PromptMessage(PromptMessage.Role.USER, "Aiko asks Claude to review First.", null),
                new PromptMessage(PromptMessage.Role.USER, null, ResourceUri.document("p1", "n1")));
        assertThatThrownBy(() -> review.render(Map.of())).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The argument notes is required: Id of the notes");
        assertThatThrownBy(() -> review.render(Map.of("notes", "n9"))).isInstanceOf(ToolFailure.class)
                .hasMessage("There are no notes with the id n9");
        assertThat(review.complete("notes", "n")).containsExactly("n1");
        assertThatThrownBy(() -> review.complete("focus", "")).isInstanceOf(AssertionError.class)
                .hasMessage("The prompt test.shelf.review declares no completer for focus; it declares completers "
                        + "for [notes]");
    }

    @Test
    @DisplayName("fails a prompt that attaches another project's resource, returns null or suggests too much")
    void failsCarelessPrompts() {
        final ModuleTester tester = ModuleTester.of(ShelfModule.class);

        assertThatThrownBy(() -> tester.prompt(CARELESS).render(new Review("n1", Optional.empty())))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("attaches parison://projects/elsewhere/documents/n1, a resource of another "
                        + "project than test-project");
        assertThatThrownBy(() -> tester.prompt(SILENT).render(new Review("n1", Optional.empty())))
                .isInstanceOf(AssertionError.class).hasMessageContaining("returned null");
        assertThatThrownBy(() -> tester.prompt(CARELESS).complete("notes", ""))
                .isInstanceOf(AssertionError.class).hasMessageContaining("returned 101 values; the most are 100");
    }

    @Test
    @DisplayName("reads a resource by address, and checks that every listed one reads")
    void readsByAddress() throws ToolFailure {
        final ResourceRun text = ModuleTester.of(ShelfModule.class).resource(TEXT).documents(FIRST, SECOND);

        assertThat(text.read(TEXT.uri("test-project", Map.of("notes", "n2"))))
                .isEqualTo(ResourceContent.text("two", "text/plain"));
        text.assertListedReadable();
        text.assertForgets(SECOND);
        assertThatThrownBy(() -> text.read(TEXT.uri("p2", Map.of("notes", "n2"))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("an address in another project");
        assertThatThrownBy(() -> text.read(CACHED.uri("test-project", Map.of("notes", "n2"))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("does not match its template");
        assertThatThrownBy(() -> text.read(ResourceUri.document("test-project", "n2")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("not an address of module test.shelf");
    }

    @Test
    @DisplayName("a resource that keeps what it read fails the forget check; one that lists strays fails the list")
    void catchesLeaks() {
        final ModuleTester tester = ModuleTester.of(ShelfModule.class);

        assertThatThrownBy(() -> tester.resource(CACHED).documents(FIRST, SECOND).assertForgets(SECOND))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("still shows document n2 after the caller lost access to it")
                .hasMessageContaining("cached/n2.txt is still listed")
                .hasMessageContaining("cached/n2.txt still reads as");
        assertThatThrownBy(() -> tester.resource(STRAY).documents(FIRST).list())
                .isInstanceOf(AssertionError.class).hasMessageContaining("an address in another project");
        assertThatThrownBy(() -> tester.resource(CACHED).documents(FIRST).assertForgets(SECOND))
                .isInstanceOf(AssertionError.class).hasMessage("The document n2 is not one of the run's documents");
    }

    @Test
    @DisplayName("a scope resolver may report only the module's own scopes, by value or as a whole")
    void checksDeclaredScopes() {
        final DocumentDefinition<Notes> notes = ModuleTester.of(ShelfModule.class).definition().document(NOTES)
                .orElseThrow();
        final ScopeRun<Notes> scopes = new ScopeRun<>(notes, notes.scopes(), Set.of(LINE.id()));

        assertThat(scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/lines"))))
                .isEqualTo(ScopeTouch.all(LINE));
        assertThat(scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/lines/0"))))
                .isEqualTo(ScopeTouch.of(LINE, "0"));
        assertThatThrownBy(() -> scopes.resolve(new ScopeTarget.Leaf(DocumentPath.parse("/title"))))
                .isInstanceOf(AssertionError.class)
                .hasMessage("The scope resolver of test.shelf:notes reports the scopes [ghost] for "
                        + "Leaf[path=/title], which the module does not declare; it declares [line]. Declare them "
                        + "with module.scope(...)");
    }

    @Test
    @DisplayName("the scope run knows the declared scopes, and overlapping templates are a declaration problem")
    void checksDeclarations() {
        assertThatThrownBy(() -> ModuleTester.of(ShelfModule.class).scopes(NOTES)
                .resolve(new ScopeTarget.Leaf(DocumentPath.parse("/title"))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("which the module does not declare");
        assertThatThrownBy(() -> ModuleTester.of(OverlappingModule.class).definition())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("The templates notes/{notes}.txt of resource test.shelf.text and "
                        + "notes/{any} of resource test.shelf.any can match the same address")
                .hasMessageContaining("The template projects/{project}.txt of resource test.shelf.per_project has the "
                        + "variable project");
    }

    /**
     * The arguments of the fixture prompts.
     *
     * @param notes the notes' id
     * @param focus what to look at first
     */
    public record Review(@ToolField("Id of the notes") @NotNull String notes,
                         @ToolField("What to look at first") @NotNull Optional<String> focus) {
    }

    /**
     * A module with prompts and resources that behave well and badly.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ShelfModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public ShelfModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Shelf");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty)
                    .scopes(target -> {
                        final String path = ((ScopeTarget.Leaf) target).path().toString();
                        if (path.equals("/lines")) {
                            return ScopeTouch.all(LINE);
                        }
                        return path.startsWith("/lines/") ? ScopeTouch.of(LINE, path.substring(7))
                                : ScopeTouch.of(ScopeRef.of(ID, "ghost"), "x");
                    });
            module.scope(LINE).title("Line").values(context -> List.of(new ScopeValue("0", "First line")));
            module.prompt(REVIEW, call -> {
                final ProjectDocument<Notes> notes = call.documents().documents(NOTES).stream()
                        .filter(document -> document.id().equals(call.input().notes())).findFirst()
                        .orElseThrow(() -> new ToolFailure("There are no notes with the id " + call.input().notes()));
                return PromptMessages.user(call.caller().person() + " asks " + call.caller().agent()
                        + " to review " + notes.name() + ".").resource(ResourceUri.document(call.project(),
                        notes.id()));
            }).title("Review").description("Reviews notes.").complete("notes", (prefix, documents) ->
                    documents.documents(NOTES).stream().map(ProjectDocument::id)
                            .filter(id -> id.startsWith(prefix)).toList());
            module.prompt(CARELESS, call -> PromptMessages.user("Look.")
                            .resource(ResourceUri.document("elsewhere", call.input().notes())))
                    .title("Careless").description("Attaches a resource of another project.")
                    .complete("notes", (prefix, documents) -> IntStream.range(0, 101).mapToObj(String::valueOf)
                            .toList());
            module.prompt(SILENT, call -> null).title("Silent").description("Returns nothing.");
            module.resource(TEXT, new Lines(false)).title("Text").description("Notes as text.");
            module.resource(CACHED, new Lines(true)).title("Cached").description("Notes as text, kept.");
            module.resource(STRAY, new Stray()).title("Stray").description("Lists another project's notes.");
        }
    }

    /**
     * A module with two resources whose templates overlap, and one whose template has a variable {@code project}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class OverlappingModule implements ParisonModule {

        /**
         * Creates the module.
         */
        public OverlappingModule() {
        }

        /**
         * Declares the module.
         *
         * @param module the specification
         */
        @Override
        public void define(@NotNull final ModuleSpec module) {
            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Shelf");
            module.document(NOTES).data(new DataVersion(1), TestBootstraps.schemas(NOTES.typeReference(), 1))
                    .initial(Notes::empty);
            module.resource(TEXT, new Lines(false)).title("Text").description("Notes as text.");
            module.resource(ResourceRef.of(ID, "any", "notes/{any}", "text/plain"), new Lines(false)).title("Any")
                    .description("Anything below notes.");
            module.resource(ResourceRef.of(ID, "per_project", "projects/{project}.txt", "text/plain"),
                    new Lines(false)).title("Per project").description("Names the project variable.");
        }
    }

    /**
     * Offers notes as text, reading through the call or keeping what it read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Lines implements ResourceProvider {

        /**
         * The texts read so far by id, when the provider keeps them.
         */
        @NotNull
        private final Map<String, String> kept = new ConcurrentHashMap<>();

        /**
         * Whether the provider keeps what it read.
         */
        private final boolean keeps;

        /**
         * Creates the provider.
         *
         * @param keeps whether it keeps what it read, the mistake the forget check catches
         */
        Lines(final boolean keeps) {
            this.keeps = keeps;
        }

        /**
         * Lists one resource per notes document, and every kept one.
         *
         * @param call what the caller may read
         * @return the resources
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            final ResourceRef ref = this.keeps ? CACHED : TEXT;
            final List<String> ids = new ArrayList<>(call.documents().documents(NOTES).stream()
                    .map(ProjectDocument::id).toList());
            this.kept.keySet().stream().filter(id -> !ids.contains(id)).forEach(ids::add);
            return ids.stream().map(id -> new ResourceEntry(ref.uri(call.project(), Map.of("notes", id)), id, null,
                    "text/plain")).toList();
        }

        /**
         * Reads one notes document as text.
         *
         * @param call      what the caller may read
         * @param variables the notes' id
         * @return the text
         * @throws ToolFailure if there are no such notes
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            final String id = variables.get("notes");
            final String known = this.kept.get(id);
            if (known != null) {
                return ResourceContent.text(known, "text/plain");
            }
            final String text = String.join("\n", call.documents().documents(NOTES).stream()
                    .filter(document -> document.id().equals(id)).findFirst()
                    .orElseThrow(() -> new ToolFailure("There are no notes with the id " + id)).content().lines());
            if (this.keeps) {
                this.kept.put(id, text);
            }
            return ResourceContent.text(text, "text/plain");
        }
    }

    /**
     * Lists an address of another project.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Stray implements ResourceProvider {

        /**
         * Creates the provider.
         */
        Stray() {
        }

        /**
         * Lists one address in another project.
         *
         * @param call what the caller may read
         * @return the stray address
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            return List.of(new ResourceEntry(STRAY.uri("elsewhere", Map.of("notes", "n1")), "Stray", null,
                    "text/plain"));
        }

        /**
         * Reads nothing.
         *
         * @param call      what the caller may read
         * @param variables the notes' id
         * @return an empty text
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables) {
            return ResourceContent.text("", "text/plain");
        }
    }
}
