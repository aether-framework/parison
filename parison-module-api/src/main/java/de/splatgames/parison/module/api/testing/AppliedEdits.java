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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.tool.edit.Edit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The documents of a test run after the host applied the tool's edits, with the code the server applies them with.
 *
 * <p>The host applies a call all or nothing: when every edit applies, or its new value is already there, the documents
 * show every edit; when one edit is refused, because the value it replaces is no longer the value the tool read, the
 * place does not exist, or a rule of the module refuses it, the documents are exactly the fixtures and
 * {@link #refused()} names what was refused. What the server would do with the edits beyond that, such as keeping them
 * as suggestions in a waiting mode, does not change what is shown here: the documents are what accepting the call
 * stores.
 *
 * <p>For a run narrowed by scopes ({@link ToolRun#narrowedTo}), {@link #outOfScope()} lists the changed values the
 * server's write guard refuses for that caller; the server then stores nothing of the call, although the documents
 * here still show what accepting it stores. {@link #touched()} tells what the stored change touches, narrowed or not.
 * {@snippet lang=java id=testAppliedEdits :
 * final Glossary after = result.applied().assertStored().document(GlossaryModule.GLOSSARY, "g1");
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolRunResult#applied()
 */
public final class AppliedEdits {

    /**
     * The documents after the call, as JSON by reference.
     */
    @NotNull
    @Unmodifiable
    private final Map<DocumentRef, JsonNode> documents;

    /**
     * The documents the call created, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<DocumentRef> created;

    /**
     * The edits refused, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<Edit> refused;

    /**
     * The edits whose new value was already there, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<Edit> already;

    /**
     * Returns the codec of a document type of the module, or {@code null} for a foreign type.
     */
    @NotNull
    private final Function<DocumentType<?>, Codec<?>> codecs;

    /**
     * The changed values the write guard refuses for the run's caller, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<DocumentPath> outOfScope;

    /**
     * What the stored change touches.
     */
    @NotNull
    private final ScopeTouch touched;

    /**
     * The sentences of the document types' edit guards that refused the call, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<String> guardRefusals;

    /**
     * Creates the result.
     *
     * @param documents the documents after the call
     * @param created   the documents the call created
     * @param refused   the edits refused
     * @param already   the edits whose new value was already there
     * @param codecs     the codec of each document type of the module
     * @param outOfScope the changed values the write guard refuses for the run's caller
     * @param touched    what the stored change touches
     * @param guardRefusals the sentences of the edit guards that refused the call
     */
    AppliedEdits(@NotNull final Map<DocumentRef, JsonNode> documents,
                 @NotNull final List<DocumentRef> created,
                 @NotNull final List<Edit> refused,
                 @NotNull final List<Edit> already,
                 @NotNull final Function<DocumentType<?>, Codec<?>> codecs,
                 @NotNull final List<DocumentPath> outOfScope,
                 @NotNull final ScopeTouch touched,
                 @NotNull final List<String> guardRefusals) {
        this.documents = Map.copyOf(documents);
        this.created = List.copyOf(created);
        this.refused = List.copyOf(refused);
        this.already = List.copyOf(already);
        this.codecs = codecs;
        this.outOfScope = List.copyOf(outOfScope);
        this.touched = touched;
        this.guardRefusals = List.copyOf(guardRefusals);
    }

    /**
     * Returns whether the host stores the call: no edit was refused.
     *
     * @return {@code true} if every edit applied or was already there
     */
    @Contract(pure = true)
    public boolean stored() {
        return this.refused.isEmpty();
    }

    /**
     * Checks that the host stores the call.
     *
     * @return this result
     * @throws AssertionError if an edit was refused; the message names every refused edit
     */
    @NotNull
    @Contract("-> this")
    public AppliedEdits assertStored() {
        if (!this.refused.isEmpty()) {
            final StringBuilder message = new StringBuilder("The host refuses the call and stores nothing; refused:");
            for (final String sentence : this.guardRefusals) {
                message.append("\n  ").append(sentence);
            }
            for (final Edit edit : this.refused) {
                message.append("\n  ").append(edit);
            }
            throw new AssertionError(message.toString());
        }
        return this;
    }

    /**
     * Returns the edits the host refused, which make it store nothing of the call.
     *
     * @return the refused edits in order; empty if the call is stored
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Edit> refused() {
        return this.refused;
    }

    /**
     * Returns the sentences with which the edit guards of the changed documents refused the call, as the host answers
     * them with {@code 409}; see {@link de.splatgames.parison.module.api.document.DocumentSpec#guard}. A call a guard
     * refuses stores nothing, and {@link #refused()} names all of its edits.
     *
     * @return the sentences in order; empty if no guard refused the call
     * @since 0.1.0
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<String> guardRefusals() {
        return this.guardRefusals;
    }

    /**
     * Returns the changed values the server's write guard refuses for the run's caller, which make the server store
     * nothing of the call.
     *
     * <p>Each is the path of a changed value as the guard sees it: a leaf of a document stored whole, a leaf of the
     * head below {@code /head}, or a changed part as {@code /parts/<key>}, each resolved by the module's scope
     * resolver and checked against the scopes the run is narrowed by. Empty for a caller narrowed by no scope, for a
     * module without a resolver, and for a call that stores nothing anyway.
     *
     * @return the refused values in order; empty if the guard lets the call through
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<DocumentPath> outOfScope() {
        return this.outOfScope;
    }

    /**
     * Returns what the stored change touches: the union of what the module's scope resolver reports for each changed
     * value, whoever calls.
     *
     * @return the touch; {@link ScopeTouch#none()} if the call stores nothing or the module has no resolver
     */
    @NotNull
    @Contract(pure = true)
    public ScopeTouch touched() {
        return this.touched;
    }

    /**
     * Returns the edits whose new value was already in place; they count as done.
     *
     * @return the edits in order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Edit> already() {
        return this.already;
    }

    /**
     * Returns the documents the call created.
     *
     * @return their references in order, stable ids counting up from
     *         {@code 00000000-0000-7000-8000-000000000001}; empty if the call is not
     *         stored
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<DocumentRef> created() {
        return this.created;
    }

    /**
     * Returns whether a document exists after the call.
     *
     * @param document the document
     * @return {@code false} if it was deleted or never existed
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @Contract(pure = true)
    public boolean exists(@NotNull final DocumentRef document) {
        return this.documents.containsKey(Objects.requireNonNull(document, "document"));
    }

    /**
     * Returns a document's content after the call, as JSON.
     *
     * @param document the document
     * @return a copy of its content: the whole content of a document stored whole, the
     *         {@code {"head": ..., "parts": {...}}} form of one stored in parts
     * @throws NullPointerException if {@code document} is {@code null}
     * @throws AssertionError       if the document does not exist after the call
     */
    @NotNull
    public JsonNode json(@NotNull final DocumentRef document) {
        final JsonNode content = this.documents.get(Objects.requireNonNull(document, "document"));
        if (content == null) {
            throw new AssertionError("The document " + document.id() + " does not exist after the call");
        }
        return content.deepCopy();
    }

    /**
     * Returns a document's content after the call, decoded.
     *
     * @param <T>      the Java type of the content
     * @param type     the document's type
     * @param document the document
     * @return the content
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError       if the document does not exist after the call, the type is not one of the
     *                              module's, or the content does not decode, which the server would refuse to store
     */
    @NotNull
    public <T> T document(@NotNull final DocumentType<T> type, @NotNull final DocumentRef document) {
        Objects.requireNonNull(type, "type");
        final JsonNode content = this.json(document);
        @SuppressWarnings("unchecked")
        final Codec<T> codec = (Codec<T>) this.codecs.apply(type);
        if (codec == null) {
            throw new AssertionError("The document type " + type.id() + " is not one of the module's");
        }
        final DataResult<T> decoded = codec.parse(JsonNodeOps.INSTANCE, content);
        return decoded.result().orElseThrow(() -> new AssertionError("The document " + document.id() + " does not "
                + "decode as " + type.id() + " after the call: " + decoded.error().orElse("")));
    }

    /**
     * Returns a document's content after the call, decoded, by the document's id.
     *
     * @param <T>  the Java type of the content
     * @param type the document's type
     * @param id   the document's id, as the fixture names it
     * @return the content
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError       if the document does not exist after the call, the type is not one of the
     *                              module's, or the content does not decode
     */
    @NotNull
    public <T> T document(@NotNull final DocumentType<T> type, @NotNull final String id) {
        return this.document(type, DocumentRef.of(id));
    }

    /**
     * Describes the result.
     *
     * @return a text for debugging
     */
    @NotNull
    @Override
    public String toString() {
        return "AppliedEdits[" + this.documents.size() + " documents, " + this.refused.size() + " refused, "
                + this.created.size() + " created]";
    }
}
