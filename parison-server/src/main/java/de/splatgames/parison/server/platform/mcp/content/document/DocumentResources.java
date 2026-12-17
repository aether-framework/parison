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

package de.splatgames.parison.server.platform.mcp.content.document;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.platform.mcp.content.ListedResource;
import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.modules.agent.ModuleCall;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lists and reads the resources of documents for an agent: every document as JSON, and in each export format of its
 * type.
 *
 * <h2>What an agent sees</h2>
 * Exactly the documents its effective access lets it read: every list and read goes through
 * {@link DocumentService} as the agent, which narrows by the person's role, folders, module rules and the
 * connection's grant, and every read also asks the agent's effective access itself before anything is read. A
 * document the agent may not read answers exactly as one
 * that does not exist, with {@link #missing(String)}. Pending suggestions are never part of a document, so they never
 * appear here.
 *
 * <h2>Formats</h2>
 * A format writes the document as its module's code writes it for an export, with the module's own documents as the
 * agent sees them for context and without contributions of other modules, so no other module's code runs and no
 * document outside the agent's reach takes part. A format that writes one file reads as that file; one that writes
 * several reads as a JSON list of its files, each with its own address.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentResources {

    /**
     * The media type of a document's JSON content and of a format's list of files.
     */
    @NotNull
    public static final String JSON = "application/json";

    /**
     * The most bytes one resource holds; a larger document is read in parts through the tools.
     */
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    /**
     * Media types by file extension, for the files formats write.
     */
    @NotNull
    private static final Map<String, String> TYPES = Map.ofEntries(Map.entry("csv", "text/csv"),
            Map.entry("tsv", "text/tab-separated-values"), Map.entry("json", JSON), Map.entry("xml", "application/xml"),
            Map.entry("tmx", "application/xml"), Map.entry("tsx", "application/xml"), Map.entry("tmj", JSON),
            Map.entry("tsj", JSON), Map.entry("yaml", "application/yaml"), Map.entry("yml", "application/yaml"),
            Map.entry("txt", "text/plain"), Map.entry("md", "text/markdown"), Map.entry("html", "text/html"),
            Map.entry("po", "text/plain"), Map.entry("properties", "text/plain"), Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"), Map.entry("zip", "application/zip"));

    /**
     * Media types that hold text whatever their subtype says.
     */
    @NotNull
    private static final Set<String> TEXTUAL = Set.of(JSON, "application/xml", "application/yaml");

    /**
     * Logs formats that fail.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(DocumentResources.class);

    /**
     * Lists and reads documents as the agent.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds where documents lie.
     */
    @NotNull
    private final ToolQueries queries;

    /**
     * Opens calls to module code for formats.
     */
    @NotNull
    private final ModuleCalls calls;

    /**
     * Writes JSON.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Creates the reader.
     *
     * @param documents lists and reads documents as the agent
     * @param queries   finds where documents lie
     * @param calls     opens calls to module code for formats
     * @param json      writes JSON
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentResources(@NotNull final DocumentService documents,
                             @NotNull final ToolQueries queries,
                             @NotNull final ModuleCalls calls,
                             @NotNull final JsonMapper json) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.queries = Objects.requireNonNull(queries, "queries");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.json = Objects.requireNonNull(json, "json");
    }

    /**
     * Returns the sentence for a resource that does not exist or that the agent may not read; both read the same.
     *
     * @param uri the address
     * @return the sentence
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @NotNull
    public static String missing(@NotNull final String uri) {
        return "There is no resource " + Objects.requireNonNull(uri, "uri");
    }

    /**
     * Lists the documents of a project an agent may read, without content.
     *
     * @param actor the agent and its person
     * @param reach the project as the agent reaches it
     * @return the documents, ordered by module, type and name
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<DocumentEntity> readable(@NotNull final Actor actor, @NotNull final ProjectReach reach) {
        Objects.requireNonNull(reach, "reach");
        final List<DocumentEntity> listed;
        try {
            listed = ActingAs.call(actor, () -> this.documents.list(reach.projectId(), actor.person()));
        } catch (final ApiException unreachable) {
            return List.of();
        }
        final List<DocumentEntity> readable = new ArrayList<>();
        for (final DocumentEntity document : listed) {
            if (reach.access().may(Action.READ, place(document))) {
                readable.add(document);
            }
        }
        return List.copyOf(readable);
    }

    /**
     * Returns the text of a readable document that a search looks through: its stored content, or, where its type
     * hides rows from some readers, the content as the actor reads it, so a search never finds what the actor may not
     * see.
     *
     * @param actor    the agent and its person
     * @param reach    the project as the agent reaches it
     * @param document a document of {@link #readable}
     * @return the text, or an empty text if the actor can no longer read the document
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String searchText(@NotNull final Actor actor,
                             @NotNull final ProjectReach reach,
                             @NotNull final DocumentEntity document) {
        Objects.requireNonNull(reach, "reach");
        final boolean hides;
        try {
            hides = this.documents.definition(document.moduleId(), document.typeName()).rowVisibility().isPresent();
        } catch (final ApiException missing) {
            return document.content();
        }
        if (!hides) {
            return document.content();
        }
        try {
            return ActingAs.call(actor, () -> this.documents.read(reach.projectId(), document.id(), actor.person()))
                    .content().toString();
        } catch (final ApiException unreadable) {
            return "";
        }
    }

    /**
     * Lists the resources of the documents of a project an agent may read: each as JSON, then in each format.
     *
     * @param actor the agent and its person
     * @param reach the project as the agent reaches it
     * @return the resources, by document in the order of {@link #readable}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ListedResource> list(@NotNull final Actor actor, @NotNull final ProjectReach reach) {
        final List<ListedResource> listed = new ArrayList<>();
        for (final DocumentEntity document : this.readable(actor, reach)) {
            final DocumentAddress address = DocumentAddress.json(document.projectId(), document.id());
            listed.add(new ListedResource(address.toUri(), document.name(), JSON));
            for (final DocumentFormat<?> format : this.formats(document)) {
                listed.add(new ListedResource(address.inFormat(format.name()).toUri(), document.name() + " ("
                        + format.displayName() + ")", typeOf(format.shape().extension())));
            }
        }
        return List.copyOf(listed);
    }

    /**
     * Returns the names of the formats of a document an agent may read.
     *
     * @param actor    the agent and its person
     * @param reach    the project as the agent reaches it
     * @param document the document's id
     * @return the names, in declaration order; empty if the agent may not read the document
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> formats(@NotNull final Actor actor,
                                @NotNull final ProjectReach reach,
                                @NotNull final UUID document) {
        final DocumentPlace place = this.queries.places(reach.projectId(), List.of(document)).get(document);
        if (place == null || !reach.access().may(Action.READ, place)) {
            return List.of();
        }
        Objects.requireNonNull(actor, "actor");
        return this.definition(place.moduleId(), place.typeName()).map(definition -> definition.formats().stream()
                .map(DocumentFormat::name).toList()).orElse(List.of());
    }

    /**
     * Reads one resource of a document.
     *
     * @param actor   the agent and its person
     * @param reach   the project of the address, as the agent reaches it
     * @param address the address
     * @return the content
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException with {@link #missing(String)} if there is no such resource the agent may read,
     *                                  or with a sentence for the agent if it exists but cannot be read as one
     *                                  resource
     */
    @NotNull
    public ResourceRead read(@NotNull final Actor actor,
                             @NotNull final ProjectReach reach,
                             @NotNull final DocumentAddress address) {
        Objects.requireNonNull(actor, "actor");
        if (!reach.projectId().equals(address.project())) {
            throw new IllegalArgumentException(missing(address.uri()));
        }
        final DocumentPlace place = this.queries.places(reach.projectId(), List.of(address.document()))
                .get(address.document());
        if (place == null || !reach.access().may(Action.READ, place)) {
            throw new IllegalArgumentException(missing(address.uri()));
        }
        final DocumentContent content = this.content(actor, reach, address);
        if (address.format() == null) {
            final String text = this.json.writeValueAsString(content.content());
            requireSize(address, text.length());
            return new ResourceRead(address.toUri(), JSON, text, null);
        }
        return this.formatted(actor, reach, place, address, content);
    }

    /**
     * Reads a document whole as the agent.
     *
     * @param actor   the agent and its person
     * @param reach   the project
     * @param address the address, for the sentences
     * @return the content
     * @throws IllegalArgumentException if the document cannot be read
     */
    @NotNull
    private DocumentContent content(@NotNull final Actor actor,
                                    @NotNull final ProjectReach reach,
                                    @NotNull final DocumentAddress address) {
        try {
            return ActingAs.call(actor, () -> this.documents.read(reach.projectId(), address.document(),
                    actor.person(), false));
        } catch (final ApiException refused) {
            if (refused.status().value() == 404 || refused.status().value() == 403) {
                throw new IllegalArgumentException(missing(address.uri()), refused);
            }
            throw new IllegalArgumentException("The document behind " + address.uri() + " cannot be read now: "
                    + refused.getMessage(), refused);
        }
    }

    /**
     * Writes a document in one of its formats and answers the address's file, or the list of files.
     *
     * @param actor   the agent and its person
     * @param reach   the project
     * @param place   where the document lies
     * @param address the address, naming a format
     * @param content the content
     * @return the resource
     * @throws IllegalArgumentException if the format or the file does not exist, or the format cannot write the
     *                                  document
     */
    @NotNull
    private ResourceRead formatted(@NotNull final Actor actor,
                                   @NotNull final ProjectReach reach,
                                   @NotNull final DocumentPlace place,
                                   @NotNull final DocumentAddress address,
                                   @NotNull final DocumentContent content) {
        final Optional<DocumentDefinition<?>> definition = this.definition(place.moduleId(), place.typeName());
        final DocumentFormat<?> format = definition.flatMap(found -> found.formats().stream()
                .filter(candidate -> candidate.name().equals(address.format())).findFirst()
                .map(candidate -> (DocumentFormat<?>) candidate)).orElse(null);
        if (definition.isEmpty() || format == null || !reach.modules().contains(place.moduleId())) {
            throw new IllegalArgumentException(missing(address.uri()));
        }
        final FileSet files;
        try (ModuleCall call = this.calls.open(reach.access(), actor, reach.projectId(),
                ModuleId.of(place.moduleId()))) {
            files = write(definition.get(), format, content.content(), FormatContext.of(Extensions.none(),
                    call.documents(), call.services()));
        } catch (final IllegalArgumentException | IllegalStateException failed) {
            LOG.warn("The format {} of {} could not write the document {} for an agent", format.name(),
                    place.moduleId() + ":" + place.typeName(), place.documentId(), failed);
            throw new IllegalArgumentException("The document cannot be written as " + format.name() + " now; read "
                    + DocumentAddress.json(address.project(), address.document()).uri() + " instead", failed);
        } catch (final RuntimeException failed) {
            LOG.warn("The format {} of the module {} failed for an agent", format.name(), place.moduleId(), failed);
            throw new IllegalArgumentException("The format " + format.name() + " of the module " + place.moduleId()
                    + " failed to write the document; this is a fault of the module. Read "
                    + DocumentAddress.json(address.project(), address.document()).uri() + " instead", failed);
        }
        if (address.file() != null) {
            if (!files.contains(address.file())) {
                throw new IllegalArgumentException(missing(address.uri()));
            }
            return this.file(address, address.file(), files);
        }
        if (files.size() == 1) {
            return this.file(address, files.paths().getFirst(), files);
        }
        final ObjectNode list = JsonNodeFactory.instance.objectNode();
        list.put("format", format.name());
        final ArrayNode entries = list.putArray("files");
        for (final String path : files.paths()) {
            final ObjectNode entry = entries.addObject();
            entry.put("path", path);
            entry.put("uri", address.file(path).uri());
            entry.put("mimeType", typeOf(path));
            entry.put("bytes", files.bytes(path).length);
        }
        return new ResourceRead(address.toUri(), JSON, this.json.writeValueAsString(list), null);
    }

    /**
     * Answers one file of a format.
     *
     * @param address the address asked for
     * @param path    the file's path
     * @param files   the format's files
     * @return the resource, text when the file is text in UTF-8, else bytes
     * @throws IllegalArgumentException if the file is larger than one resource may be
     */
    @NotNull
    private ResourceRead file(@NotNull final DocumentAddress address,
                              @NotNull final String path,
                              @NotNull final FileSet files) {
        final byte[] bytes = files.bytes(path);
        requireSize(address, bytes.length);
        final String type = typeOf(path);
        if (type.startsWith("text/") || TEXTUAL.contains(type)) {
            final Optional<String> text = utf8(bytes);
            if (text.isPresent()) {
                return new ResourceRead(address.toUri(), type, text.get(), null);
            }
        }
        return new ResourceRead(address.toUri(), type, null, bytes);
    }

    /**
     * Returns the formats of a stored document's type.
     *
     * @param document the document
     * @return the formats; none if the module is not installed
     */
    @NotNull
    private List<? extends DocumentFormat<?>> formats(@NotNull final DocumentEntity document) {
        return this.definition(document.moduleId(), document.typeName()).<List<? extends DocumentFormat<?>>>map(
                DocumentDefinition::formats).orElse(List.of());
    }

    /**
     * Returns the definition of a document type, if its module is installed.
     *
     * @param moduleId the module
     * @param typeName the type
     * @return the definition, or empty
     */
    @NotNull
    private Optional<DocumentDefinition<?>> definition(@NotNull final String moduleId,
                                                       @NotNull final String typeName) {
        try {
            return Optional.of(this.documents.definition(moduleId, typeName));
        } catch (final ApiException missing) {
            return Optional.empty();
        }
    }

    /**
     * Writes content with a format, decoding it with the type's codec first.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param format     the format
     * @param content    the content in the current data version
     * @param context    the context of the write
     * @return the files
     * @throws IllegalStateException if the codec cannot decode the content
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T> FileSet write(@NotNull final DocumentDefinition<T> definition,
                                     @NotNull final DocumentFormat<?> format,
                                     @NotNull final JsonNode content,
                                     @NotNull final FormatContext context) {
        final Codec<T> codec = definition.codec();
        final T decoded = codec.parse(JsonNodeOps.INSTANCE, content).getOrThrow(message ->
                new IllegalStateException("Stored content of " + definition.type().id() + " does not decode: "
                        + message));
        final FileSet files = ((DocumentFormat<T>) format).write(decoded, context);
        if (files == null) {
            throw new IllegalStateException("The format " + format.name() + " wrote nothing");
        }
        return files;
    }

    /**
     * Refuses a resource larger than one read may hold.
     *
     * @param address the address
     * @param size    its size in bytes or characters
     * @throws IllegalArgumentException if it is too large
     */
    private static void requireSize(@NotNull final DocumentAddress address, final long size) {
        if (size > MAX_BYTES) {
            throw new IllegalArgumentException(address.uri() + " is too large to read as one resource (" + size
                    + " bytes); read the document in pieces with the document_read or document_parts_read tools");
        }
    }

    /**
     * Returns where a stored document lies.
     *
     * @param document the document
     * @return the place
     */
    @NotNull
    private static DocumentPlace place(@NotNull final DocumentEntity document) {
        return new DocumentPlace(document.projectId(), document.id(), document.moduleId(), document.typeName(),
                document.folderId());
    }

    /**
     * Returns the media type of a file by its extension.
     *
     * @param path the file's path or extension
     * @return the media type, {@code application/octet-stream} for an unknown extension
     */
    @NotNull
    static String typeOf(@Nullable final String path) {
        if (path == null) {
            return "application/octet-stream";
        }
        final int dot = path.lastIndexOf('.');
        final String extension = (dot < 0 ? path : path.substring(dot + 1)).toLowerCase(Locale.ROOT);
        return TYPES.getOrDefault(extension, "application/octet-stream");
    }

    /**
     * Decodes bytes as UTF-8, strictly.
     *
     * @param bytes the bytes
     * @return the text, or empty if they are not UTF-8
     */
    @NotNull
    private static Optional<String> utf8(@NotNull final byte[] bytes) {
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString());
        } catch (final CharacterCodingException binary) {
            return Optional.empty();
        }
    }
}
