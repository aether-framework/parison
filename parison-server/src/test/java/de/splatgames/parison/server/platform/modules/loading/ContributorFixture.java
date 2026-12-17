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

package de.splatgames.parison.server.platform.modules.loading;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.TreeNode;
import tools.jackson.databind.JsonNode;

/**
 * Builds a directory of real module jars for the tests that bring files of two modules into a project: the Translation
 * module's jar as the build made it, and the jar of {@code test.contributor}, a module that exists for these tests only
 * and is never shipped.
 *
 * <p>{@code test.contributor} keeps rosters: documents of type {@code roster}, a list of members with a name and the
 * speaker name their lines carry. Its CSV format {@code csv} writes {@code roster.csv}, reads it back, and recognizes a
 * CSV file from elsewhere by a header with the columns {@code name} and {@code speaker}, so a file with
 * {@code key,name,speaker} is claimed by it and by Translation alike. When Translation is installed, its integration
 * contributes the export column {@code character} to Translation's CSV export: the name of the roster member whose
 * speaker name says a line, compared without regard to case. It also contributes a second format to Translation's
 * tables, {@value #TSV}: one file {@code translations.tsv} with a column {@code key} and one column per locale,
 * which it reads back and recognizes by its extension and a first line starting with {@code key} and a tab. Four
 * more formats for the tables exist to test how an export and an import contain a contributor: {@code speakers}
 * writes the names of the rosters its context shows, {@code throws} fails while it writes and while it reads
 * {@code .bad} files, {@code nothing} returns no file set, and {@code stray} writes another file than its shape
 * declares and fails while it recognizes {@code .stray} files.
 *
 * <p>The module also uses Translation's service {@code core.translation/strings@1}, and keeps data of its own inside
 * Translation's tables. The contributed format {@value #LOOKUP} writes {@code strings.lines}: for every key of the
 * table, each string the service finds with that key, its source text, the state of each language and, where the entry
 * holds one, the module's {@value #NOTE} payload with its data version. The roster's second own format {@code lines}
 * writes {@code roster.lines}: per member, the source text of the key {@code cast.<speaker>} through the same service,
 * or {@code no strings} when the service is not there. The payload type {@value #NOTE} is in data version 2; version 1
 * named its one field {@code text}, version 2 names it {@code note}.
 *
 * <p>It also keeps boards, documents of type {@code board} stored in parts: a title and an optional background file
 * in the head and chunks of cell values, parts of the kind {@code cells} under keys such as {@code cells/0,0}, each a
 * record with a list {@code values} and an optional {@code image} file. Boards are in data version 2: version 1 named
 * the title {@code name} and held one {@code value} per chunk.
 *
 * <p>Sheets, documents of type {@code sheet} stored whole, refer to files and to roster members: an optional
 * {@code image}, a list of {@code sprites} each with an {@code image}, and an optional {@code lead}, a reference of the
 * module's own kind {@code test.contributor/member}, which the module declares, whose target is the member's name.
 * Sheets work in the project's languages: taking them on writes the list {@code languages}. A sheet may name a roster
 * of the project in {@code roster}, a document reference to the roster. Comments on a sheet may point at a note: their
 * anchor is the payload {@value #NOTE}, a record with the one text {@code note}, not blank. Its one format
 * {@code manifest} writes {@code sheet.manifest} (one file, {@code <name>.manifest} in an archive): a line
 * {@code title <title>}, a line {@code image <path> <width>x<height>} with the image's path relative to the file,
 * {@code -} where the file is missing or hidden, and its size where it is an image, a line
 * {@code sprite <name> <path>} per sprite, and a line {@code roster <path>} with the path of the roster's exported
 * file. It reads such a file back, resolving the paths
 * against the files and documents of the same import, recognizes {@code .manifest} files starting with
 * {@code title }, and in the linking pass makes the first member of its roster its lead when it has none.
 *
 * <p>Canvases, documents of type {@code canvas} stored in parts for live editing, have a head with a size (720 by
 * 480 cells for a new one), the grid kind {@code tiles} whose layers {@code ground}, {@code roof}, {@code l1},
 * {@code l2} and so on accept cells inside that size, and the object kind {@code pins} of named pins whose names have
 * at most 32 characters, each with optional text properties. A pin created live on the layer {@code numbered} gets
 * the number {@code nextPin} of the head, which rises by one, as a map gives a new object its Tiled id.
 *
 * <p>The module is compiled from the sources below against the module API and Translation's jar, into a directory that
 * is not on the test class path, so the server loads it as it loads any third-party jar: its integration finds
 * Translation's API in Translation's jar only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContributorFixture {

    /**
     * The id of the fixture module.
     */
    public static final String ID = "test.contributor";

    /**
     * The header of the column the module contributes to Translation's CSV export, as the export names it.
     */
    public static final String COLUMN = ID + ":character";

    /**
     * The name of the format the module contributes to Translation's tables.
     */
    public static final String TSV = "tsv";

    /**
     * The name of the format that looks the table's keys up through Translation's service.
     */
    public static final String LOOKUP = "lookup";

    /**
     * The id of the module's payload type, which it keeps on entries of Translation's tables.
     */
    public static final String NOTE = ID + ":note";

    /**
     * The entry point of the fixture module.
     */
    private static final String ENTRY_POINT = "fixture.contributor.ContributorModule";

    /**
     * The file name of Translation's jar in the directory of the test modules.
     */
    private static final String TRANSLATION_JAR = "parison-module-translation.jar";

    /**
     * The sources of the fixture module, by file path.
     */
    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry("fixture/contributor/ContributorModule.java", """
                    package fixture.contributor;

                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.ModuleSpec;
                    import de.splatgames.parison.module.api.ParisonModule;
                    import de.splatgames.parison.module.api.payload.PayloadType;

                    public final class ContributorModule implements ParisonModule {
                        public static final ModuleId ID = ModuleId.of("test.contributor");
                        public static final DocumentType<Roster> ROSTER = DocumentType.of(ID, "roster", Roster.class);
                        public static final PayloadType NOTE = PayloadType.of(ID, "note");

                        public ContributorModule() {
                        }

                        @Override
                        public void define(ModuleSpec module) {
                            final ModuleId translation = ModuleId.of("core.translation");
                            module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Contributor")
                                    .optionalDependency(translation, "^0.1")
                                    .integration(translation, () -> new ContributorTranslation());
                            module.payload(NOTE, NoteData.CURRENT, new NoteData());
                            module.document(ROSTER).data(RosterData.CURRENT, new RosterData())
                                    .initial(Roster::empty).format(new RosterCsv()).format(new RosterLines());
                            module.document(Board.TYPE).data(BoardData.CURRENT, new BoardData())
                                    .initial(Board::empty).parts(Board.PARTS);
                            module.document(Canvas.TYPE).data(RosterData.CURRENT, new RosterData())
                                    .initial(Canvas::empty).parts(Canvas.PARTS);
                            module.document(Sheet.TYPE).data(SheetData.CURRENT, new SheetData())
                                    .initial(Sheet::empty).languages(Sheet::languages, Sheet::adopt)
                                    .format(new SheetManifest()).comments(Note.ANCHOR);
                            module.referenceKind(MemberRef.MEMBER);
                        }
                    }
                    """),
            Map.entry("fixture/contributor/BoardData.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.TypeReference;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
                    import de.splatgames.aether.datafixers.api.fix.DataFix;
                    import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
                    import java.util.function.UnaryOperator;
                    import java.util.stream.Stream;

                    public final class BoardData implements DataFixerBootstrap {
                        public static final DataVersion CURRENT = new DataVersion(2);

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                            fixes.register(Board.TYPE.typeReference(), new Fix("name-to-title",
                                    input -> input.remove("name").set("title", input.get("name"))));
                            fixes.register(Board.CELLS.typeReference(Board.TYPE), new Fix("value-to-values",
                                    input -> input.remove("value").set("values",
                                            input.createList(Stream.of(input.get("value"))))));
                        }

                        record Fix(String name, UnaryOperator<Dynamic<Object>> change) implements DataFix<Object> {
                            @Override
                            public DataVersion fromVersion() {
                                return new DataVersion(1);
                            }

                            @Override
                            public DataVersion toVersion() {
                                return CURRENT;
                            }

                            @Override
                            public Dynamic<Object> apply(TypeReference type, Dynamic<Object> input,
                                                         DataFixerContext context) {
                                return this.change.apply(input);
                            }
                        }
                    }
                    """),
            Map.entry("fixture/contributor/Board.java", """
                    package fixture.contributor;

                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.parts.DocumentParts;
                    import de.splatgames.parison.module.api.parts.PartKind;
                    import de.splatgames.parison.module.api.parts.PartedContent;
                    import de.splatgames.parison.module.api.reference.AssetRef;
                    import java.util.List;
                    import java.util.Map;
                    import java.util.Optional;
                    import java.util.TreeMap;

                    public record Board(String title, Optional<AssetRef> background, Map<String, Board.Cells> cells) {
                        public static final DocumentType<Board> TYPE = DocumentType.of(ContributorModule.ID,
                                "board", Board.class);
                        public static final PartKind<Cells> CELLS = PartKind.of("cells", Cells.class);
                        public static final DocumentParts<Board, Head> PARTS = DocumentParts
                                .of(Head.class, Board::split, Board::assemble).withKind(CELLS);

                        public static Board empty() {
                            return new Board("", Optional.empty(), Map.of());
                        }

                        static PartedContent<Head> split(Board board) {
                            final PartedContent.Builder<Head> content = PartedContent.builder(
                                    new Head(board.title(), board.background()));
                            board.cells().forEach((at, cells) -> content.part(CELLS, CELLS.key(at), cells));
                            return content.build();
                        }

                        static Board assemble(PartedContent<Head> content) {
                            final Map<String, Cells> cells = new TreeMap<>();
                            content.parts(CELLS).forEach((key, value) -> cells.put(
                                    key.value().substring("cells/".length()), value));
                            return new Board(content.head().title(), content.head().background(), cells);
                        }

                        public record Head(String title, Optional<AssetRef> background) {
                        }

                        public record Cells(List<Integer> values, Optional<AssetRef> image) {
                        }
                    }
                    """),
            Map.entry("fixture/contributor/Sheet.java", """
                    package fixture.contributor;

                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.document.ProjectLanguages;
                    import de.splatgames.parison.module.api.reference.AssetRef;
                    import de.splatgames.parison.module.api.reference.DocumentRef;
                    import java.util.List;
                    import java.util.Optional;

                    public record Sheet(String title, Optional<AssetRef> image, List<Sheet.Sprite> sprites,
                                        Optional<MemberRef> lead, List<String> languages,
                                        Optional<DocumentRef> roster) {
                        public static final DocumentType<Sheet> TYPE = DocumentType.of(ContributorModule.ID,
                                "sheet", Sheet.class);

                        public static Sheet empty() {
                            return new Sheet("", Optional.empty(), List.of(), Optional.empty(), List.of(),
                                    Optional.empty());
                        }

                        static Sheet adopt(Sheet sheet, ProjectLanguages languages) {
                            return new Sheet(sheet.title(), sheet.image(), sheet.sprites(), sheet.lead(),
                                    languages.languages(), sheet.roster());
                        }

                        public record Sprite(String name, AssetRef image) {
                        }
                    }
                    """),
            Map.entry("fixture/contributor/SheetManifest.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.result.DataResult;
                    import de.splatgames.parison.module.api.format.AssetInfo;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileRecognition;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.module.api.reference.AssetRef;
                    import de.splatgames.parison.module.api.reference.DocumentRef;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.Optional;

                    final class SheetManifest implements DocumentFormat<Sheet> {
                        @Override
                        public String name() {
                            return "manifest";
                        }

                        @Override
                        public String displayName() {
                            return "Sheet manifest";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("sheet.manifest");
                        }

                        @Override
                        public boolean canRead() {
                            return true;
                        }

                        @Override
                        public Optional<FileRecognition> recognition() {
                            return Optional.of(FileRecognition.extensions("manifest")
                                    .sniff(head -> head.firstLine().startsWith("title ")));
                        }

                        @Override
                        public FileSet write(Sheet content) {
                            return this.write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(Sheet content, FormatContext context) {
                            final StringBuilder text = new StringBuilder("title " + content.title() + "\\n");
                            content.image().ifPresent(image -> {
                                text.append("image ").append(context.assets().relativePath(image).orElse("-"));
                                context.assets().info(image).filter(AssetInfo::isImage).ifPresent(info -> text
                                        .append(' ').append(info.width()).append('x').append(info.height()));
                                text.append("\\n");
                            });
                            for (final Sheet.Sprite sprite : content.sprites()) {
                                text.append("sprite ").append(sprite.name()).append(' ')
                                        .append(context.assets().relativePath(sprite.image()).orElse("-"))
                                        .append("\\n");
                            }
                            content.roster().flatMap(ref -> context.documents().relativePath(ref.id()))
                                    .ifPresent(path -> text.append("roster ").append(path).append("\\n"));
                            return FileSet.builder().text("sheet.manifest", text.toString()).build();
                        }

                        @Override
                        public DataResult<Sheet> read(FileSet files, Sheet current) {
                            return this.read(files, current, FormatContext.empty());
                        }

                        @Override
                        public DataResult<Sheet> read(FileSet files, Sheet current, FormatContext context) {
                            final String text = files.text("sheet.manifest");
                            if (text == null) {
                                return DataResult.error("sheet.manifest is missing");
                            }
                            String title = "";
                            Optional<AssetRef> image = Optional.empty();
                            final List<Sheet.Sprite> sprites = new ArrayList<>();
                            Optional<DocumentRef> roster = Optional.empty();
                            for (final String line : text.split("\\n")) {
                                final String[] words = line.split(" ");
                                if (line.startsWith("title ")) {
                                    title = line.substring("title ".length());
                                } else if (words[0].equals("image") && words.length >= 2) {
                                    image = context.assets().byPath(words[1]);
                                } else if (words[0].equals("sprite") && words.length == 3) {
                                    final Optional<AssetRef> found = context.assets().byPath(words[2]);
                                    if (found.isPresent()) {
                                        sprites.add(new Sheet.Sprite(words[1], found.get()));
                                    }
                                } else if (words[0].equals("roster") && words.length == 2) {
                                    roster = context.documents().byPath(words[1]).map(DocumentRef::of);
                                }
                            }
                            return DataResult.success(new Sheet(title, image, sprites, current.lead(),
                                    current.languages(), roster));
                        }

                        @Override
                        public DataResult<Sheet> readNew(FileSet files, Sheet initial, FormatContext context) {
                            return this.read(files, initial, context);
                        }

                        @Override
                        public DataResult<Sheet> link(Sheet content, FormatContext context) {
                            if (content.lead().isPresent() || content.roster().isEmpty()) {
                                return DataResult.success(content);
                            }
                            for (final ProjectDocument<Roster> roster : context.project()
                                    .documents(ContributorModule.ROSTER)) {
                                if (roster.id().equals(content.roster().get().id())
                                        && !roster.content().members().isEmpty()) {
                                    return DataResult.success(new Sheet(content.title(), content.image(),
                                            content.sprites(), Optional.of(new MemberRef(roster.content().members()
                                            .getFirst().name())), content.languages(), content.roster()));
                                }
                            }
                            return DataResult.success(content);
                        }
                    }
                    """),
            Map.entry("fixture/contributor/MemberRef.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.codec.Codec;
                    import de.splatgames.parison.module.api.LocalizedText;
                    import de.splatgames.parison.module.api.data.RecordCodecs;
                    import de.splatgames.parison.module.api.reference.ReferenceKind;

                    public record MemberRef(String name) {
                        public static final ReferenceKind MEMBER = ReferenceKind.of(ContributorModule.ID, "member",
                                LocalizedText.of("Member"));
                        public static final Codec<MemberRef> CODEC = MEMBER.codec(
                                RecordCodecs.derive(MemberRef.class), MemberRef::name);
                    }
                    """),
            Map.entry("fixture/contributor/SheetData.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class SheetData implements DataFixerBootstrap {
                        public static final DataVersion CURRENT = new DataVersion(1);

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                        }
                    }
                    """),
            Map.entry("fixture/contributor/Note.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.codec.Codec;
                    import de.splatgames.parison.module.api.comment.CommentAnchor;
                    import de.splatgames.parison.module.api.data.RecordCodecs;

                    public record Note(String note) {
                        public static final Codec<Note> CODEC = RecordCodecs.derive(Note.class);
                        public static final CommentAnchor<Note> ANCHOR = CommentAnchor.of(ContributorModule.NOTE,
                                CODEC);

                        public Note {
                            if (note.isBlank()) {
                                throw new IllegalArgumentException("A note says something");
                            }
                        }
                    }
                    """),
            Map.entry("fixture/contributor/NoteData.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.TypeReference;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
                    import de.splatgames.aether.datafixers.api.fix.DataFix;
                    import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class NoteData implements DataFixerBootstrap {
                        public static final DataVersion CURRENT = new DataVersion(2);

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                            fixes.register(ContributorModule.NOTE.typeReference(), new DataFix<Object>() {
                                @Override
                                public String name() {
                                    return "text-to-note";
                                }

                                @Override
                                public DataVersion fromVersion() {
                                    return new DataVersion(1);
                                }

                                @Override
                                public DataVersion toVersion() {
                                    return CURRENT;
                                }

                                @Override
                                public Dynamic<Object> apply(TypeReference type, Dynamic<Object> input,
                                                             DataFixerContext context) {
                                    return input.getOptional("text")
                                            .map(text -> input.remove("text").set("note", text)).orElse(input);
                                }
                            });
                        }
                    }
                    """),
            Map.entry("fixture/contributor/RosterLines.java", """
                    package fixture.contributor;

                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.translation.api.StringInfo;
                    import de.splatgames.parison.translation.api.TranslationApi;
                    import de.splatgames.parison.translation.api.TranslationStrings;
                    import java.util.List;
                    import java.util.Locale;
                    import java.util.Optional;

                    final class RosterLines implements DocumentFormat<Roster> {
                        @Override
                        public String name() {
                            return "lines";
                        }

                        @Override
                        public String displayName() {
                            return "Lines";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("roster.lines");
                        }

                        @Override
                        public FileSet write(Roster content) {
                            return this.write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(Roster content, FormatContext context) {
                            final Optional<TranslationStrings> strings = context.services()
                                    .find(TranslationApi.STRINGS, "^1.0");
                            if (strings.isEmpty()) {
                                return FileSet.builder().text("roster.lines", "no strings\\n").build();
                            }
                            final StringBuilder lines = new StringBuilder();
                            for (final Roster.Member member : content.members()) {
                                final List<StringInfo> found = strings.get()
                                        .find("cast." + member.speaker().toLowerCase(Locale.ROOT));
                                lines.append(member.name()).append('\\t')
                                        .append(found.isEmpty() ? "-" : found.getFirst().source().orElse("-"))
                                        .append('\\n');
                            }
                            return FileSet.builder().text("roster.lines", lines.toString()).build();
                        }
                    }
                    """),
            Map.entry("fixture/contributor/TableLookup.java", """
                    package fixture.contributor;

                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.payload.ContributedPayload;
                    import de.splatgames.parison.translation.table.TranslationTable;
                    import de.splatgames.parison.translation.api.StringInfo;
                    import de.splatgames.parison.translation.api.TranslationApi;
                    import de.splatgames.parison.translation.api.TranslationStrings;
                    import java.util.Map;
                    import java.util.Optional;

                    final class TableLookup implements DocumentFormat<TranslationTable> {
                        @Override
                        public String name() {
                            return "lookup";
                        }

                        @Override
                        public String displayName() {
                            return "Fixture lookup";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file("strings.lines");
                        }

                        @Override
                        public FileSet write(TranslationTable content) {
                            return this.write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(TranslationTable content, FormatContext context) {
                            final Optional<TranslationStrings> strings = context.services()
                                    .find(TranslationApi.STRINGS, "^1.0");
                            final StringBuilder lines = new StringBuilder();
                            if (strings.isEmpty()) {
                                lines.append("no strings\\n");
                            }
                            for (final TranslationTable.Entry entry : content.entries()) {
                                for (final StringInfo info : strings.map(found -> found.find(entry.key()))
                                        .orElse(java.util.List.of())) {
                                    lines.append(info.tableName()).append('\\t').append(info.key()).append('\\t')
                                            .append(info.source().orElse("-"));
                                    for (final Map.Entry<String, ?> status : info.status().entrySet()) {
                                        lines.append('\\t').append(status.getKey()).append('=')
                                                .append(status.getValue());
                                    }
                                    final Optional<ContributedPayload> note = strings.get().payload(info.table(),
                                            info.entry(), ContributorModule.NOTE);
                                    if (note.isPresent()) {
                                        lines.append("\\tnote@").append(note.get().version().getVersion())
                                                .append('=').append(note.get().data());
                                    }
                                    lines.append('\\n');
                                }
                            }
                            return FileSet.builder().text("strings.lines", lines.toString()).build();
                        }
                    }
                    """),
            Map.entry("fixture/contributor/Canvas.java", """
                    package fixture.contributor;

                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.parts.Anchored;
                    import de.splatgames.parison.module.api.parts.DocumentParts;
                    import de.splatgames.parison.module.api.parts.grid.Grid;
                    import de.splatgames.parison.module.api.parts.grid.GridChunk;
                    import de.splatgames.parison.module.api.parts.object.ObjectBucket;
                    import de.splatgames.parison.module.api.parts.object.ObjectSet;
                    import de.splatgames.parison.module.api.parts.PartKind;
                    import de.splatgames.parison.module.api.parts.PartedContent;
                    import de.splatgames.parison.module.api.parts.Stamped;
                    import java.util.Map;
                    import java.util.Optional;

                    public record Canvas(Head head, Grid ground, ObjectSet<Pin> pins) {
                        public static final DocumentType<Canvas> TYPE = DocumentType.of(ContributorModule.ID,
                                "canvas", Canvas.class);
                        public static final PartKind<GridChunk> TILES = Grid.kind("tiles");
                        public static final PartKind<ObjectBucket<Pin>> PINS = ObjectSet.kind("pins", Pin.class);
                        public static final DocumentParts<Canvas, Head> PARTS = DocumentParts
                                .of(Head.class, Canvas::split, Canvas::assemble)
                                .withGrid(TILES, (head, edit) -> !edit.layer().matches("ground|roof|l[0-9]+")
                                        ? Optional.of("unknown-layer")
                                        : edit.within(0, 0, head.width(), head.height()) ? Optional.empty()
                                        : Optional.of("out-of-bounds"))
                                .withObjects(PINS, (head, edit) -> edit.after() != null
                                        && edit.after().name().length() > 32 ? Optional.of("name-too-long")
                                        : Optional.empty(), (head, layer, pin) -> !layer.equals("numbered")
                                        ? new Stamped<>(head, pin)
                                        : new Stamped<>(new Head(head.width(), head.height(), head.nextPin() + 1),
                                                new Pin(pin.name(), pin.x(), pin.y(), pin.properties(),
                                                        Optional.of(head.nextPin()))));

                        public static Canvas empty() {
                            return new Canvas(new Head(720, 480, 1), new Grid(), new ObjectSet<>());
                        }

                        static PartedContent<Head> split(Canvas canvas) {
                            final PartedContent.Builder<Head> content = PartedContent.builder(canvas.head());
                            canvas.ground().toParts(content, TILES, "ground");
                            canvas.pins().toParts(content, PINS, "markers");
                            return content.build();
                        }

                        static Canvas assemble(PartedContent<Head> content) {
                            return new Canvas(content.head(), Grid.fromParts(content, TILES, "ground"),
                                    ObjectSet.fromParts(content, PINS, "markers"));
                        }

                        public record Head(int width, int height, int nextPin) {
                        }

                        public record Pin(String name, double x, double y,
                                          Optional<Map<String, String>> properties,
                                          Optional<Integer> number) implements Anchored {
                        }
                    }
                    """),
            Map.entry("fixture/contributor/Roster.java", """
                    package fixture.contributor;

                    import java.util.List;

                    public record Roster(List<Roster.Member> members) {
                        public static Roster empty() {
                            return new Roster(List.of());
                        }

                        public record Member(String name, String speaker) {
                        }
                    }
                    """),
            Map.entry("fixture/contributor/RosterData.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
                    import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
                    import de.splatgames.aether.datafixers.api.schema.Schema;
                    import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
                    import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;

                    public final class RosterData implements DataFixerBootstrap {
                        public static final DataVersion CURRENT = new DataVersion(1);

                        @Override
                        public void registerSchemas(SchemaRegistry schemas) {
                            schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
                        }

                        @Override
                        public void registerFixes(FixRegistrar fixes) {
                        }
                    }
                    """),
            Map.entry("fixture/contributor/RosterCsv.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.result.DataResult;
                    import de.splatgames.parison.module.api.format.text.CsvTable;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileHead;
                    import de.splatgames.parison.module.api.format.FileRecognition;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.Locale;
                    import java.util.Optional;

                    public final class RosterCsv implements DocumentFormat<Roster> {
                        private static final String FILE = "roster.csv";

                        @Override
                        public String name() {
                            return "csv";
                        }

                        @Override
                        public String displayName() {
                            return "CSV";
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file(FILE);
                        }

                        @Override
                        public Optional<FileRecognition> recognition() {
                            return Optional.of(FileRecognition.extensions("csv").sniff(RosterCsv::looksLikeRoster));
                        }

                        @Override
                        public FileSet write(Roster content) {
                            final List<List<String>> rows = new ArrayList<>();
                            rows.add(List.of("name", "speaker"));
                            for (final Roster.Member member : content.members()) {
                                rows.add(List.of(member.name(), member.speaker()));
                            }
                            return FileSet.builder().text(FILE, CsvTable.write(rows)).build();
                        }

                        @Override
                        public boolean canRead() {
                            return true;
                        }

                        @Override
                        public DataResult<Roster> read(FileSet files, Roster current) {
                            final String text = files.text(FILE);
                            if (text == null) {
                                return DataResult.error("The file " + FILE + " is missing");
                            }
                            final DataResult<List<List<String>>> parsed = CsvTable.parse(text);
                            if (parsed.isError() || parsed.result().orElseThrow().isEmpty()) {
                                return DataResult.error(FILE + " has no header");
                            }
                            final List<List<String>> rows = parsed.result().orElseThrow();
                            final List<String> header = header(rows.getFirst());
                            final int name = header.indexOf("name");
                            final int speaker = header.indexOf("speaker");
                            if (name < 0) {
                                return DataResult.error(FILE + ", row 1: the header needs a column \\"name\\"");
                            }
                            final List<Roster.Member> members = new ArrayList<>();
                            for (final List<String> row : rows.subList(1, rows.size())) {
                                if (row.stream().allMatch(String::isBlank)) {
                                    continue;
                                }
                                if (row.size() != header.size()) {
                                    return DataResult.error(FILE + ": a row has " + row.size() + " cells, the header "
                                            + header.size());
                                }
                                members.add(new Roster.Member(row.get(name).strip(),
                                        speaker < 0 ? "" : row.get(speaker).strip()));
                            }
                            return DataResult.success(new Roster(List.copyOf(members)));
                        }

                        static boolean looksLikeRoster(FileHead head) {
                            final DataResult<List<List<String>>> parsed = CsvTable.parse(head.firstLine());
                            if (parsed.isError() || parsed.result().orElseThrow().isEmpty()) {
                                return false;
                            }
                            final List<String> header = header(parsed.result().orElseThrow().getFirst());
                            return header.contains("name") && header.contains("speaker");
                        }

                        private static List<String> header(List<String> row) {
                            return row.stream().map(cell -> cell.strip().toLowerCase(Locale.ROOT)).toList();
                        }
                    }
                    """),
            Map.entry("fixture/contributor/TableTsv.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.result.DataResult;
                    import de.splatgames.parison.module.api.document.DocumentType;
                    import de.splatgames.parison.module.api.ModuleId;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileRecognition;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.translation.table.TranslationTable;
                    import java.util.ArrayList;
                    import java.util.LinkedHashMap;
                    import java.util.List;
                    import java.util.Map;
                    import java.util.Optional;

                    final class TableTsv implements DocumentFormat<TranslationTable> {
                        static final DocumentType<TranslationTable> TABLE = DocumentType.of(
                                ModuleId.of("core.translation"), "table", TranslationTable.class);
                        private static final String FILE = "translations.tsv";

                        @Override
                        public String name() {
                            return "tsv";
                        }

                        @Override
                        public String displayName() {
                            return "TSV (tab-separated)";
                        }

                        @Override
                        public Map<String, String> displayNameTranslations() {
                            return Map.of("de", "TSV (tabulatorgetrennt)", "ja", "TSV（タブ区切り）");
                        }

                        @Override
                        public Optional<String> description() {
                            return Optional.of("One table with a column per language, separated by tabs");
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file(FILE);
                        }

                        @Override
                        public Optional<FileRecognition> recognition() {
                            return Optional.of(FileRecognition.extensions("tsv")
                                    .sniff(head -> head.firstLine().startsWith("key\\t")));
                        }

                        @Override
                        public FileSet write(TranslationTable content) {
                            final StringBuilder text = new StringBuilder("key");
                            for (final String locale : content.locales()) {
                                text.append('\\t').append(locale);
                            }
                            text.append('\\n');
                            for (final TranslationTable.Entry entry : content.entries()) {
                                text.append(entry.key());
                                for (final String locale : content.locales()) {
                                    final TranslationTable.Text value = entry.texts().get(locale);
                                    text.append('\\t').append(value == null ? "" : value.text());
                                }
                                text.append('\\n');
                            }
                            return FileSet.builder().text(FILE, text.toString()).build();
                        }

                        @Override
                        public boolean canRead() {
                            return true;
                        }

                        @Override
                        public DataResult<TranslationTable> read(FileSet files, TranslationTable current) {
                            final String text = files.text(FILE);
                            if (text == null) {
                                return DataResult.error("The file " + FILE + " is missing");
                            }
                            final List<String> lines = text.lines().filter(line -> !line.isBlank()).toList();
                            if (lines.isEmpty() || !lines.getFirst().startsWith("key\\t")) {
                                return DataResult.error(FILE + ", line 1: the header starts with key and a tab");
                            }
                            final List<String> locales = List.of(lines.getFirst().split("\\t", -1)).subList(1,
                                    lines.getFirst().split("\\t", -1).length);
                            final List<TranslationTable.Entry> entries = new ArrayList<>();
                            try {
                                for (final String line : lines.subList(1, lines.size())) {
                                    final String[] cells = line.split("\\t", -1);
                                    final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>();
                                    for (int column = 1; column < cells.length && column <= locales.size(); column++) {
                                        if (!cells[column].isEmpty()) {
                                            texts.put(locales.get(column - 1), TranslationTable.Text.of(cells[column]));
                                        }
                                    }
                                    entries.add(TranslationTable.Entry.create(cells[0], texts, Optional.empty()));
                                }
                                return DataResult.success(new TranslationTable(locales.getFirst(), locales,
                                        entries));
                            } catch (final IllegalArgumentException | IndexOutOfBoundsException exception) {
                                return DataResult.error(FILE + ": " + exception.getMessage());
                            }
                        }
                    }
                    """),
            Map.entry("fixture/contributor/TableExtra.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.result.DataResult;
                    import de.splatgames.parison.module.api.format.DocumentFormat;
                    import de.splatgames.parison.module.api.format.ExportShape;
                    import de.splatgames.parison.module.api.format.FileRecognition;
                    import de.splatgames.parison.module.api.format.FileSet;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.translation.table.TranslationTable;
                    import java.util.Optional;

                    final class TableExtra implements DocumentFormat<TranslationTable> {
                        private final String mode;

                        TableExtra(String mode) {
                            this.mode = mode;
                        }

                        @Override
                        public String name() {
                            return this.mode;
                        }

                        @Override
                        public String displayName() {
                            return "Fixture " + this.mode;
                        }

                        @Override
                        public ExportShape shape() {
                            return ExportShape.file(switch (this.mode) {
                                case "speakers" -> "speakers.txt";
                                case "throws" -> "broken.bin";
                                case "nothing" -> "nothing.dat";
                                default -> "stray.log";
                            });
                        }

                        @Override
                        public boolean canRead() {
                            return this.mode.equals("throws") || this.mode.equals("stray");
                        }

                        @Override
                        public Optional<FileRecognition> recognition() {
                            if (this.mode.equals("throws")) {
                                return Optional.of(FileRecognition.extensions("bad"));
                            }
                            if (this.mode.equals("stray")) {
                                return Optional.of(FileRecognition.extensions("stray").sniff(head -> {
                                    throw new IllegalStateException("broken sniff");
                                }));
                            }
                            return Optional.empty();
                        }

                        @Override
                        public FileSet write(TranslationTable content) {
                            return this.write(content, FormatContext.empty());
                        }

                        @Override
                        public FileSet write(TranslationTable content, FormatContext context) {
                            switch (this.mode) {
                                case "speakers" -> {
                                    final StringBuilder names = new StringBuilder();
                                    for (final ProjectDocument<Roster> roster
                                            : context.project().documents(ContributorModule.ROSTER)) {
                                        names.append(roster.name()).append('\\n');
                                    }
                                    return FileSet.builder().text("speakers.txt", names.toString()).build();
                                }
                                case "throws" -> throw new IllegalStateException("broken format");
                                case "nothing" -> {
                                    return null;
                                }
                                default -> {
                                    return FileSet.builder().text("other.txt", "not where it belongs").build();
                                }
                            }
                        }

                        @Override
                        public DataResult<TranslationTable> read(FileSet files, TranslationTable current) {
                            throw new NoClassDefFoundError("fixture/contributor/Missing");
                        }
                    }
                    """),
            Map.entry("fixture/contributor/ContributorTranslation.java", """
                    package fixture.contributor;

                    import de.splatgames.aether.datafixers.api.DataVersion;
                    import de.splatgames.parison.module.api.extension.IntegrationSpec;
                    import de.splatgames.parison.module.api.extension.ModuleIntegration;
                    import de.splatgames.parison.module.api.format.FormatContext;
                    import de.splatgames.parison.module.api.format.ProjectDocument;
                    import de.splatgames.parison.translation.api.EntryView;
                    import de.splatgames.parison.translation.api.ExportColumn;
                    import de.splatgames.parison.translation.api.TranslationApi;
                    import java.util.Optional;

                    final class ContributorTranslation implements ModuleIntegration, ExportColumn {
                        @Override
                        public void define(IntegrationSpec spec) {
                            spec.contribute(TranslationApi.EXPORT_COLUMNS, this);
                            spec.contributeFormat(TableTsv.TABLE, new DataVersion(5), new TableTsv());
                            for (final String mode : new String[] {"speakers", "throws", "nothing", "stray"}) {
                                spec.contributeFormat(TableTsv.TABLE, new DataVersion(5), new TableExtra(mode));
                            }
                            spec.contributeFormat(TableTsv.TABLE, new DataVersion(5), new TableLookup());
                        }

                        @Override
                        public String header() {
                            return "character";
                        }

                        @Override
                        public Optional<String> value(EntryView entry, FormatContext context) {
                            if (entry.speaker().isEmpty()) {
                                return Optional.empty();
                            }
                            final String speaker = entry.speaker().get().strip();
                            for (final ProjectDocument<Roster> roster
                                    : context.project().documents(ContributorModule.ROSTER)) {
                                for (final Roster.Member member : roster.content().members()) {
                                    if (member.speaker().equalsIgnoreCase(speaker)) {
                                        return Optional.of(member.name());
                                    }
                                }
                            }
                            return Optional.empty();
                        }
                    }
                    """));

    /**
     * The compiled fixture, or {@code null} before the first use.
     */
    @Nullable
    private static Path compiled;

    /**
     * The directory with the test modules, or {@code null} before the first use in this test JVM.
     */
    @Nullable
    private static Path modules;

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private ContributorFixture() {
    }

    /**
     * Returns the directory with Translation's jar and the fixture module's jar, writing it on the first call in a test
     * JVM.
     *
     * <p>Each test JVM writes a directory of its own, as the test JVMs run side by side, and writes it only once: the
     * Spring contexts of earlier test classes stay cached with these jars open, and rewriting a jar under them would
     * make their next read fail. Each jar is written beside its place and moved there, so a server never reads half of
     * one.
     *
     * @return the directory, for the server's {@code parison.modules.directory}
     */
    @NotNull
    public static synchronized Path modulesDirectory() {
        if (modules != null) {
            return modules;
        }
        final Path directory = Path.of("target", "contributor-modules-" + System.getProperty("parison.test.fork", "1"));
        try {
            Files.createDirectories(directory);
            final Path translation = directory.resolve(TRANSLATION_JAR + ".tmp");
            Files.copy(translationJar(), translation, StandardCopyOption.REPLACE_EXISTING);
            Files.move(translation, directory.resolve(TRANSLATION_JAR), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            final Path contributor = directory.resolve("test-contributor.jar.tmp");
            writeJar(contributor);
            Files.move(contributor, directory.resolve("test-contributor.jar"), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        modules = directory;
        return directory;
    }

    /**
     * Writes the fixture module's jar: its classes and the manifest its declaration produces.
     *
     * @param jar the jar to write
     * @throws IOException if the jar cannot be written
     */
    private static void writeJar(@NotNull final Path jar) throws IOException {
        final Path classes = compiled();
        final String manifest = manifest(classes).toJson();
        try (OutputStream output = Files.newOutputStream(jar);
             JarOutputStream entries = new JarOutputStream(output);
             Stream<Path> files = Files.walk(classes)) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".class")).sorted().toList()) {
                entries.putNextEntry(new JarEntry(classes.relativize(file).toString().replace(File.separatorChar,
                        '/')));
                try (InputStream input = Files.newInputStream(file)) {
                    input.transferTo(entries);
                }
                entries.closeEntry();
            }
            entries.putNextEntry(new JarEntry(ModuleManifest.RESOURCE));
            entries.write(manifest.getBytes(StandardCharsets.UTF_8));
            entries.closeEntry();
        }
    }

    /**
     * Compiles the fixture module once per test JVM.
     *
     * @return the directory with the compiled classes
     * @throws IOException if the sources or classes cannot be written
     */
    @NotNull
    private static Path compiled() throws IOException {
        if (compiled != null) {
            return compiled;
        }
        final Path root = Files.createDirectories(Path.of("target",
                "contributor-fixture-" + System.getProperty("parison.test.fork", "1")));
        final Path sources = Files.createDirectories(root.resolve("src"));
        final Path classes = Files.createDirectories(root.resolve("classes"));
        final List<String> arguments = new ArrayList<>(List.of("-proc:none", "-nowarn", "-d", classes.toString(),
                "-cp", classPath()));
        for (final Map.Entry<String, String> source : SOURCES.entrySet()) {
            final Path path = sources.resolve(source.getKey());
            Files.createDirectories(Objects.requireNonNull(path.getParent()));
            Files.writeString(path, source.getValue(), StandardCharsets.UTF_8);
            arguments.add(path.toString());
        }
        final JavaCompiler compiler = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler(),
                "the tests need a JDK with javac");
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        final int status = compiler.run(null, errors, errors, arguments.toArray(String[]::new));
        if (status != 0) {
            throw new IllegalStateException("The contributor fixture does not compile: "
                    + errors.toString(StandardCharsets.UTF_8));
        }
        compiled = classes;
        return classes;
    }

    /**
     * Returns the class path the fixture compiles against: the module API, what its signatures name, and Translation's
     * jar for Translation's API.
     *
     * @return the class path text
     */
    @NotNull
    private static String classPath() {
        final List<String> entries = new ArrayList<>();
        for (final Class<?> type : List.of(ModuleDefinition.class, DataVersion.class, SimpleTypeRegistry.class,
                JsonNode.class, TreeNode.class)) {
            entries.add(location(type).toString());
        }
        entries.add(translationJar().toString());
        return String.join(File.pathSeparator, entries);
    }

    /**
     * Returns Translation's jar as the build copied it for the tests.
     *
     * @return the jar
     */
    @NotNull
    private static Path translationJar() {
        return Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules")).resolve(TRANSLATION_JAR);
    }

    /**
     * Returns where a class was loaded from.
     *
     * @param type the class
     * @return the jar or directory
     */
    @NotNull
    private static Path location(@NotNull final Class<?> type) {
        try {
            return Path.of(Objects.requireNonNull(type.getProtectionDomain().getCodeSource()).getLocation().toURI());
        } catch (final URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Builds the manifest of the fixture module from its declaration.
     *
     * @param classes the compiled fixture
     * @return the manifest
     */
    @NotNull
    private static ModuleManifest manifest(@NotNull final Path classes) {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL(),
                translationJar().toUri().toURL()}, ContributorFixture.class.getClassLoader())) {
            final Class<? extends ParisonModule> type = Class.forName(ENTRY_POINT, true, loader)
                    .asSubclass(ParisonModule.class);
            return ModuleManifest.of(ModuleDefinition.of(type.getConstructor().newInstance()), type);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final ClassNotFoundException | NoSuchMethodException | InstantiationException
                       | IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("The fixture " + ENTRY_POINT + " cannot be defined", exception);
        }
    }
}
