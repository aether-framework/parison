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
package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.prompt.PromptMessages;
import de.splatgames.parison.module.api.prompt.PromptRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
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
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.server.content.document.notes.Notes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A fixture module that offers agents a scope, prompts and resources, some of which misbehave the ways the server
 * contains: a resolver that throws or answers nothing, a prompt that throws or attaches another project's resource,
 * a provider that lists addresses not its own or fails to read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShelfModule implements ParisonModule {

    /**
     * The module's id.
     */
    public static final ModuleId ID = ModuleId.of("acme.shelf");

    /**
     * The notes type, with a scope resolver.
     */
    public static final DocumentType<Notes> NOTES = DocumentType.of(ID, "notes", Notes.class);

    /**
     * The cards type, without a scope resolver.
     */
    public static final DocumentType<Notes> CARDS = DocumentType.of(ID, "cards", Notes.class);

    /**
     * The boards type, stored in parts.
     */
    public static final DocumentType<Board> BOARDS = DocumentType.of(ID, "boards", Board.class);

    /**
     * The kind of the boards' chunks.
     */
    public static final PartKind<Chunk> CHUNKS = PartKind.of("chunks", Chunk.class);

    /**
     * The line scope.
     */
    public static final ScopeRef LINE = ScopeRef.of(ID, "line");

    /**
     * The shelf scope, declared beside the line scope.
     */
    public static final ScopeRef SHELF = ScopeRef.of(ID, "shelf");

    /**
     * Reviews one notes document.
     */
    public static final PromptRef<Review> REVIEW = PromptRef.of(ID, "review", 1, Review.class);

    /**
     * Throws, or attaches another project's resource.
     */
    public static final PromptRef<Review> BROKEN = PromptRef.of(ID, "broken", 1, Review.class);

    /**
     * Notes as text.
     */
    public static final ResourceRef TEXT = ResourceRef.of(ID, "text", "notes/{notes}.txt", "text/plain");

    /**
     * One layer of a board as text, read part by part.
     */
    public static final ResourceRef LAYER = ResourceRef.of(ID, "layer", "boards/{board}/{layer}.txt", "text/plain");

    /**
     * The ground layer of a board, read part by part without checking first that the board is listed.
     */
    public static final ResourceRef RAW = ResourceRef.of(ID, "raw", "raw/{board}.txt", "text/plain");

    /**
     * Counts a board's chunks in one layer.
     */
    public static final PromptRef<Review> COUNT = PromptRef.of(ID, "count", 1, Review.class);

    /**
     * Lists addresses that are not its own.
     */
    public static final ResourceRef STRAY = ResourceRef.of(ID, "stray", "stray/{notes}.txt", "text/plain");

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
        module.document(NOTES).data(new DataVersion(1), new Data()).initial(Notes::empty)
                .scopes(ShelfModule::resolve);
        module.document(CARDS).data(new DataVersion(1), new Data()).initial(Notes::empty);
        module.document(BOARDS).data(new DataVersion(1), new Data()).initial(() -> new Board(""))
                .parts(DocumentParts.<Board, Board>of(Board.class, board -> PartedContent.builder(board).build(),
                        PartedContent::head).withKind(CHUNKS));
        module.scope(LINE).title("Line").values(context -> Stream.concat(context.languages().languages().stream(),
                context.documents().documents(NOTES).stream().map(ProjectDocument::id))
                .map(value -> new ScopeValue(value, value)).toList());
        module.scope(SHELF).title("Shelf").values(context -> {
            throw new IllegalStateException("The shelf values fail on purpose");
        });
        module.prompt(REVIEW, call -> {
            final ProjectDocument<Notes> notes = find(call.documents().documents(NOTES), call.input().notes());
            return PromptMessages.user("Review " + notes.name() + ": " + String.join(" / ", notes.content().lines()))
                    .resource(ResourceUri.document(call.project(), notes.id()));
        }).title("Review").description("Reviews notes.").complete("notes", (prefix, documents) -> {
            final List<String> ids = new ArrayList<>(documents.documents(NOTES).stream().map(ProjectDocument::id)
                    .filter(id -> id.startsWith(prefix)).toList());
            for (int index = 0; index < 150 && "many".equals(prefix); index++) {
                ids.add("many" + index);
            }
            if ("boom".equals(prefix)) {
                throw new IllegalStateException("The completer fails on purpose");
            }
            return ids;
        });
        module.prompt(BROKEN, call -> {
            if (call.input().notes().equals("boom")) {
                throw new IllegalStateException("The prompt fails on purpose");
            }
            return PromptMessages.user("Look.").resource(ResourceUri.document("elsewhere", call.input().notes()));
        }).title("Broken").description("Fails or attaches another project's resource.");
        module.resource(TEXT, new Text()).title("Text").description("Notes as text.");
        module.resource(LAYER, new Layer()).title("Layer").description("One layer of a board as text.");
        module.resource(RAW, (call, variables) -> ResourceContent.text(call.parts(DocumentRef.of(variables.get(
                "board")), CHUNKS, "ground").keySet().toString(), "text/plain")).title("Raw")
                .description("The ground keys of a board, read without a listing.");
        module.prompt(COUNT, call -> {
            final ListedDocument board = call.listed(BOARDS).stream()
                    .filter(listed -> listed.id().equals(call.input().notes())).findFirst()
                    .orElseThrow(() -> new ToolFailure("There is no board " + call.input().notes()));
            return PromptMessages.user(board.name() + " has " + call.parts(board.ref(), CHUNKS, "ground").size()
                    + " ground chunks.");
        }).title("Count").description("Counts a board's ground chunks.");
        module.resource(STRAY, new Stray()).title("Stray").description("Lists addresses that are not its own.");
    }

    /**
     * Resolves the lines of notes: {@code /lines} as a whole, {@code /title} to the shelf, {@code /boom} by throwing
     * and {@code /null} with no answer.
     *
     * @param target the place of the change
     * @return the touch
     */
    @NotNull
    private static ScopeTouch resolve(@NotNull final ScopeTarget target) {
        if (!(target instanceof final ScopeTarget.Leaf leaf)) {
            return ScopeTouch.of(LINE, "object");
        }
        final String path = leaf.path().toString();
        return switch (path) {
            case "/lines" -> ScopeTouch.all(LINE);
            case "/title" -> ScopeTouch.of(SHELF, "top");
            case "/boom" -> throw new IllegalStateException("The resolver fails on purpose");
            case "/null" -> nothing();
            default -> ScopeTouch.none();
        };
    }

    /**
     * Returns no answer, as a broken resolver would.
     *
     * @return {@code null}
     */
    @Nullable
    private static ScopeTouch nothing() {
        return null;
    }

    /**
     * Finds a notes document by id.
     *
     * @param documents the documents
     * @param id        the id
     * @return the document
     * @throws ToolFailure if there is none
     */
    @NotNull
    static ProjectDocument<Notes> find(@NotNull final List<ProjectDocument<Notes>> documents, @NotNull final String id)
            throws ToolFailure {
        return documents.stream().filter(document -> document.id().equals(id)).findFirst()
                .orElseThrow(() -> new ToolFailure("There are no notes with the id " + id));
    }

    /**
     * The head of a board.
     *
     * @param title the title
     */
    public record Board(@ToolField("The title") @NotNull String title) {
    }

    /**
     * A chunk of a board.
     *
     * @param cells the cells
     */
    public record Chunk(@ToolField("The cells") @NotNull List<Integer> cells) {
    }

    /**
     * The arguments of the prompts.
     *
     * @param notes the notes' id
     * @param focus what to look at first
     */
    public record Review(@ToolField("Id of the notes") @NotNull String notes,
                         @ToolField("What to look at first") @NotNull Optional<String> focus) {
    }

    /**
     * Offers notes as text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Text implements ResourceProvider {

        /**
         * Creates the provider.
         */
        Text() {
        }

        /**
         * Lists one resource per notes document.
         *
         * @param call what the caller may read
         * @return the resources
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            return call.documents().documents(NOTES).stream().map(notes -> new ResourceEntry(TEXT.uri(call.project(),
                    Map.of("notes", notes.id())), notes.name(), null, "text/plain")).toList();
        }

        /**
         * Reads one notes document; {@code boom} fails on purpose.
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
            if ("boom".equals(variables.get("notes"))) {
                throw new IllegalStateException("The read fails on purpose");
            }
            return ResourceContent.text(String.join("\n", find(call.documents().documents(NOTES),
                    variables.get("notes")).content().lines()), "text/plain");
        }
    }

    /**
     * Offers the ground layer of each board, listed without content and read part by part.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Layer implements ResourceProvider {

        /**
         * Creates the provider.
         */
        Layer() {
        }

        /**
         * Lists the ground layer of every board the caller may read.
         *
         * @param call what the caller may read
         * @return the resources
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            return call.listed(BOARDS).stream().map(board -> new ResourceEntry(LAYER.uri(call.project(),
                    Map.of("board", board.id(), "layer", "ground")), board.name(), null, "text/plain")).toList();
        }

        /**
         * Reads one layer of a board as one line per chunk.
         *
         * @param call      what the caller may read
         * @param variables the board and the layer
         * @return the text
         * @throws ToolFailure if there is no such board
         */
        @NotNull
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
                throws ToolFailure {
            final String id = variables.get("board");
            if (call.listed(BOARDS).stream().noneMatch(listed -> listed.id().equals(id))) {
                throw new ToolFailure("There is no board " + id);
            }
            final StringBuilder text = new StringBuilder();
            call.parts(DocumentRef.of(id), CHUNKS, variables.get("layer")).forEach((key, chunk) ->
                    text.append(key.value()).append('=').append(chunk.cells()).append('\n'));
            return ResourceContent.text(text.toString(), "text/plain");
        }
    }

    /**
     * Lists an address of another project, one of another template, and one of its own.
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
         * Lists the strays and one own address.
         *
         * @param call what the caller may read
         * @return the resources
         */
        @NotNull
        @Override
        public List<ResourceEntry> list(@NotNull final ResourceCall call) {
            return List.of(new ResourceEntry(STRAY.uri("elsewhere", Map.of("notes", "n1")), "Other project", null,
                            "text/plain"),
                    new ResourceEntry(TEXT.uri(call.project(), Map.of("notes", "n1")), "Other template", null,
                            "text/plain"),
                    new ResourceEntry(STRAY.uri(call.project(), Map.of("notes", "own")), "Own", null, "text/plain"));
        }

        /**
         * Reads nothing useful.
         *
         * @param call      what the caller may read
         * @param variables the notes' id
         * @return {@code null} for {@code null}, else an empty text
         */
        @Nullable
        @Override
        public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables) {
            return "null".equals(variables.get("notes")) ? null : ResourceContent.text("", "text/plain");
        }
    }

    /**
     * One schema version, no fixes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Data implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Data() {
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // One version, nothing to fix.
        }
    }
}
