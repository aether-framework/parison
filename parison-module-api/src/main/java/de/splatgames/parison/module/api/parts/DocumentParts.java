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

package de.splatgames.parison.module.api.parts;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.grid.GridEdit;
import de.splatgames.parison.module.api.parts.grid.GridRule;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectEdit;
import de.splatgames.parison.module.api.parts.object.ObjectRule;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.parts.object.ObjectStamp;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Declares that a document type is stored in parts: a head and any number of named parts, each saved, loaded,
 * migrated and recorded in the history on its own.
 *
 * <p>A large document, such as a tile map with thousands of chunks, cannot be saved whole every few seconds. Stored
 * in parts, a save sends and writes only the parts that changed, a client loads only the parts it shows, and the
 * history records the changes of one part without decoding the others. The document keeps one identity, one name and
 * one history; the parts are invisible to the people who use it.
 *
 * <h2>Usage</h2>
 * The module splits its document value into a {@link PartedContent} (a head and parts by {@link PartKey}) and
 * assembles it back, and names the {@link PartKind}s its keys use:
 * {@snippet lang=java id=declareParts :
 * module.document(BoardParts.BOARD)
 *         .data(BoardParts.CURRENT, new BoardData())
 *         .initial(Board::empty)
 *         .parts(DocumentParts.of(BoardHead.class, Board::split, Board::assemble)
 *                 .withKind(BoardParts.TILES));
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@code split} and {@code assemble} are inverse pure functions: assembling what a split returned gives a value
 *       equal to the split one, and they hold no state and do no I/O. Parison calls them on any thread: {@code split}
 *       when a whole document value is stored (a new document, an import), {@code assemble} when a whole value is
 *       needed (an export format, a test). Saves of single parts call neither.</li>
 *   <li>Every part a split returns is of a kind added with {@link #withKind(PartKind)}; a part of another kind fails
 *       the save of the whole document.</li>
 *   <li>Each part is encoded with its kind's codec and the head with the head codec; the codecs decide what is valid,
 *       exactly as a document type's codec does for whole documents.</li>
 *   <li>Each part carries the data version it was written in. A part stored in an older data version is migrated
 *       when it is read, with the fixes the document type's bootstrap registers under the kind's
 *       {@linkplain PartKind#typeReference(DocumentType) type reference}; the head is migrated under the document
 *       type's type reference.</li>
 *   <li>A document type stored in parts declares no {@code codec}, {@code progress}, {@code work} or
 *       {@code languages}: its codec is the {@linkplain #wholeCodec() whole form} built here, and the other three
 *       would need the whole document on every save.</li>
 * </ul>
 *
 * <h2>The whole form</h2>
 * Wherever a document is handled whole (the archive's own data, a whole read or save, the content a format
 * receives), its JSON form is an object with the head under {@value #HEAD} and the parts under {@value #PARTS}, an
 * object from key to part, sorted by key:
 * <pre>{@code {"head": {"title": "Harbor"}, "parts": {"tiles/0,0": {"cells": [1, 1, 2]}}}}</pre>
 *
 * <p>Instances are immutable and thread-safe as far as the codecs and functions they hold are.
 *
 * @param <T> the Java type of the document content
 * @param <H> the Java type of the head
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentSpec#parts(DocumentParts)
 */
public final class DocumentParts<T, H> {

    /**
     * The property of the whole form that holds the head.
     */
    public static final String HEAD = "head";

    /**
     * The property of the whole form that holds the parts.
     */
    public static final String PARTS = "parts";

    /**
     * Writes the failures of a module's layer functions.
     */
    @NotNull
    private static final System.Logger LOG = System.getLogger(DocumentParts.class.getName());

    /**
     * The form of a rule's reason: lower-case words joined by hyphens, at most 64 characters.
     */
    @NotNull
    private static final Pattern REASON = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    /**
     * The suffix of the key a guard is kept under beside the rules; part kind names never hold it.
     */
    @NotNull
    private static final String GUARD = "#guard";

    /**
     * The key the layers a head lists are kept under beside the rules; part kind names never hold it.
     */
    @NotNull
    private static final String LAYERS = "#layers";

    /**
     * The key an agent's head rule is kept under beside the rules; part kind names never hold it.
     */
    @NotNull
    private static final String AGENT_HEAD = "#agent-head";

    /**
     * Encodes and decodes the head.
     */
    @NotNull
    private final Codec<H> headCodec;

    /**
     * Splits a document value.
     */
    @NotNull
    private final Function<? super T, PartedContent<H>> split;

    /**
     * Assembles a document value.
     */
    @NotNull
    private final Function<? super PartedContent<H>, ? extends T> assemble;

    /**
     * The kinds by name, in the order they were added.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, PartKind<?>> kinds;

    /**
     * The rules of live edits by kind name: a {@link GridRule} for a grid kind, an {@link ObjectRule} for an object
     * kind; kinds without a rule accept every well-formed edit.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, Object> rules;

    /**
     * The stamps of created objects by kind name; kinds without one store a created object as it was sent.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, ObjectStamp<?, ?>> stamps;

    /**
     * Creates a declaration.
     *
     * @param headCodec encodes and decodes the head
     * @param split     splits a document value
     * @param assemble  assembles a document value
     * @param kinds     the kinds by name; taken over, not copied
     * @param rules     the rules of live edits by kind name; taken over, not copied
     * @param stamps    the stamps of created objects by kind name; taken over, not copied
     */
    private DocumentParts(@NotNull final Codec<H> headCodec,
                          @NotNull final Function<? super T, PartedContent<H>> split,
                          @NotNull final Function<? super PartedContent<H>, ? extends T> assemble,
                          @NotNull final Map<String, PartKind<?>> kinds,
                          @NotNull final Map<String, Object> rules,
                          @NotNull final Map<String, ObjectStamp<?, ?>> stamps) {
        this.headCodec = headCodec;
        this.split = split;
        this.assemble = assemble;
        this.kinds = Collections.unmodifiableMap(kinds);
        this.rules = Collections.unmodifiableMap(rules);
        this.stamps = Collections.unmodifiableMap(stamps);
    }

    /**
     * Returns a declaration whose head codec is derived from the head type, a public record.
     *
     * @param <T>      the Java type of the document content
     * @param <H>      the Java type of the head
     * @param headType the Java type of the head, a public record
     * @param split    splits a document value into its head and parts
     * @param assemble assembles a document value from its head and parts
     * @return the declaration, without kinds yet
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the head type is not a public record, or no codec can be derived from it
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T, H> DocumentParts<T, H> of(@NotNull final Class<H> headType,
                                                @NotNull final Function<? super T, PartedContent<H>> split,
                                                @NotNull final Function<? super PartedContent<H>, ? extends T>
                                                        assemble) {
        Objects.requireNonNull(headType, "headType");
        if (!headType.isRecord() || !Modifier.isPublic(headType.getModifiers())) {
            throw new IllegalArgumentException("The head type " + headType.getName() + " is not a public record a "
                    + "codec could be derived from; pass its codec with DocumentParts.of(codec, split, assemble)");
        }
        return of(derive(headType), split, assemble);
    }

    /**
     * Returns a declaration with a declared head codec.
     *
     * @param <T>       the Java type of the document content
     * @param <H>       the Java type of the head
     * @param headCodec encodes and decodes the head in the current data version
     * @param split     splits a document value into its head and parts
     * @param assemble  assembles a document value from its head and parts
     * @return the declaration, without kinds yet
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <T, H> DocumentParts<T, H> of(@NotNull final Codec<H> headCodec,
                                                @NotNull final Function<? super T, PartedContent<H>> split,
                                                @NotNull final Function<? super PartedContent<H>, ? extends T>
                                                        assemble) {
        return new DocumentParts<>(Objects.requireNonNull(headCodec, "headCodec"),
                Objects.requireNonNull(split, "split"), Objects.requireNonNull(assemble, "assemble"),
                new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>());
    }

    /**
     * Returns a copy that also stores parts of a kind.
     *
     * @param kind the kind
     * @return the copy, with the kind after those added before
     * @throws NullPointerException     if {@code kind} is {@code null}
     * @throws IllegalArgumentException if a kind of the same name was added already
     */
    @NotNull
    @Contract("_ -> new")
    public DocumentParts<T, H> withKind(@NotNull final PartKind<?> kind) {
        Objects.requireNonNull(kind, "kind");
        if (this.kinds.containsKey(kind.name())) {
            throw new IllegalArgumentException("A part kind named \"" + kind.name() + "\" was added already; each "
                    + "kind has a name of its own");
        }
        final Map<String, PartKind<?>> copy = new LinkedHashMap<>(this.kinds);
        copy.put(kind.name(), kind);
        return new DocumentParts<>(this.headCodec, this.split, this.assemble, copy, new LinkedHashMap<>(this.rules),
                new LinkedHashMap<>(this.stamps));
    }

    /**
     * Returns a copy that also stores the chunks of grids of a kind, and checks live edits of them with a rule.
     *
     * <p>A grid kind added with {@link #withKind(PartKind)} instead accepts every well-formed live edit; the rule is
     * how a module keeps edits inside its layers and bounds:
     * {@snippet lang=java id=withGrid :
     * final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
     *         .withGrid(SceneParts.TILES, (head, edit) -> edit.within(0, 0, head.width(), head.height())
     *                 ? Optional.empty() : Optional.of("out-of-bounds"))
     *         .withObjects(SceneParts.PINS, (head, edit) -> Optional.empty());
     * }
     *
     * @param kind the grid kind, made with {@link Grid#kind(String)}
     * @param rule checks each live edit before it is applied
     * @return the copy, with the kind after those added before
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a kind of the same name was added already, or the kind does not hold grid
     *                                  chunks
     */
    @NotNull
    @Contract("_, _ -> new")
    public DocumentParts<T, H> withGrid(@NotNull final PartKind<GridChunk> kind,
                                        @NotNull final GridRule<? super H> rule) {
        Objects.requireNonNull(rule, "rule");
        if (!Grid.isGridKind(Objects.requireNonNull(kind, "kind"))) {
            throw new IllegalArgumentException(kind + " does not hold grid chunks; make it with Grid.kind(name)");
        }
        return this.withKind(kind).withRule(kind.name(), rule);
    }

    /**
     * Returns a copy that also stores the buckets of object sets of a kind, and checks live edits of them with a rule.
     *
     * @param <O>  the Java type of the objects
     * @param kind the object kind, made with {@link ObjectSet#kind(String, Class)}
     * @param rule checks each live edit before it is applied
     * @return the copy, with the kind after those added before
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a kind of the same name was added already, or the kind does not hold
     *                                  buckets of objects
     */
    @NotNull
    @Contract("_, _ -> new")
    public <O extends Anchored> DocumentParts<T, H> withObjects(@NotNull final PartKind<ObjectBucket<O>> kind,
                                                               @NotNull final ObjectRule<? super H, ? super O> rule) {
        Objects.requireNonNull(rule, "rule");
        if (!ObjectSet.isObjectKind(Objects.requireNonNull(kind, "kind"))) {
            throw new IllegalArgumentException(kind + " does not hold objects; make it with "
                    + "ObjectSet.kind(name, type)");
        }
        return this.withKind(kind).withRule(kind.name(), rule);
    }

    /**
     * Returns a copy that also stores the buckets of object sets of a kind, checks live edits of them with a rule, and
     * stamps every object created live.
     *
     * <p>The stamp gives a created object what only the server can give it safely, such as a number counted in the
     * head; {@link ObjectStamp} says when it runs and what it may return:
     * {@snippet lang=java id=withObjectsStamped :
     * final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
     *         .withObjects(SceneParts.PINS, (head, edit) -> Optional.empty(), (head, layer, pin) ->
     *                 new Stamped<>(head, pin.name().isEmpty() ? new Pin("Marker", pin.x(), pin.y()) : pin));
     * }
     *
     * @param <O>   the Java type of the objects
     * @param kind  the object kind, made with {@link ObjectSet#kind(String, Class)}
     * @param rule  checks each live edit before it is applied
     * @param stamp stamps each object created live, before the rule sees it
     * @return the copy, with the kind after those added before
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a kind of the same name was added already, or the kind does not hold
     *                                  buckets of objects
     * @see #stampObject(JsonNode, String, String, String, JsonNode)
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public <O extends Anchored> DocumentParts<T, H> withObjects(@NotNull final PartKind<ObjectBucket<O>> kind,
                                                               @NotNull final ObjectRule<? super H, ? super O> rule,
                                                               @NotNull final ObjectStamp<H, O> stamp) {
        Objects.requireNonNull(stamp, "stamp");
        final DocumentParts<T, H> ruled = this.withObjects(kind, rule);
        final Map<String, ObjectStamp<?, ?>> copy = new LinkedHashMap<>(ruled.stamps);
        copy.put(kind.name(), stamp);
        return new DocumentParts<>(ruled.headCodec, ruled.split, ruled.assemble, new LinkedHashMap<>(ruled.kinds),
                new LinkedHashMap<>(ruled.rules), copy);
    }

    /**
     * Stamps an object about to be created live with the stamp of its kind.
     *
     * <p>Parison calls this under the document's lock before it checks and stores a live creation; a module does not
     * need to. The head and the object are decoded with their codecs, stamped, and encoded again.
     *
     * @param head    the stored head in the current data version
     * @param kind    the name of the object kind
     * @param layer   the layer
     * @param id      the object's id
     * @param created the object as the client sent it
     * @return the head and object to store, both as given when the kind has no stamp; else an error whose message is
     *         the reason to refuse the creation: {@code invalid-head} if the head does not decode, {@code invalid} if
     *         the object does not decode or what the stamp returns does not encode, {@code refused} if the stamp
     *         throws or returns {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    public DataResult<Stamped<JsonNode, JsonNode>> stampObject(@NotNull final JsonNode head,
                                                              @NotNull final String kind,
                                                              @NotNull final String layer,
                                                              @NotNull final String id,
                                                              @NotNull final JsonNode created) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(created, "created");
        final ObjectStamp<?, ?> stamp = this.stamps.get(Objects.requireNonNull(kind, "kind"));
        final PartKind<?> partKind = this.kinds.get(kind);
        if (stamp == null || partKind == null) {
            return DataResult.success(new Stamped<>(head, created));
        }
        final H decoded = this.headCodec.parse(JsonNodeOps.INSTANCE, head).result().orElse(null);
        if (decoded == null) {
            return DataResult.error("invalid-head");
        }
        final Anchored object = decodeObject(partKind, id, created);
        if (object == null) {
            return DataResult.error("invalid");
        }
        final Stamped<?, ?> stamped;
        try {
            stamped = ((ObjectStamp) stamp).stamp(decoded, layer, object);
        } catch (final RuntimeException exception) {
            return DataResult.error("refused");
        }
        if (stamped == null) {
            return DataResult.error("refused");
        }
        final JsonNode headAfter = encodeHead(this.headCodec, stamped.head());
        final JsonNode objectAfter = encodeObject(partKind, id, stamped.object());
        if (headAfter == null || objectAfter == null) {
            return DataResult.error("invalid");
        }
        return DataResult.success(new Stamped<>(headAfter, objectAfter));
    }

    /**
     * Guards the objects of a kind: a live {@code objects.delete} of an object that a document the person sees refers
     * to with a reference of {@code guard} is refused with the reason {@code in-use}.
     *
     * <p>The target id such a reference names is {@code <document id>#<object id>}: the id of the document that holds
     * the object, a number sign, and the object's stable id. A module that lets other modules point at its objects
     * declares the kind with {@link ModuleSpec#referenceKind(ReferenceKind)}, marks the codec of its reference value
     * with it, and guards the object kind here:
     * {@snippet lang=java id=guardObjects :
     * final ReferenceKind pin = ReferenceKind.of(ModuleId.of("acme.scenes"), "pin", LocalizedText.of("Pin"));
     * final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
     *         .withObjects(SceneParts.PINS, (head, edit) -> Optional.empty())
     *         .withGuard(SceneParts.PINS, pin);
     * }
     *
     * <h4>Contract</h4>
     * <ul>
     *   <li>Only documents the person sees count, as for "used in": an object only hidden documents refer to is
     *       deleted like any other, and nothing is learned about those documents. Documents in the trash do not
     *       count.</li>
     *   <li>Only the live delete is guarded, and, for a guard declared with
     *       {@link #withGuard(PartKind, ReferenceKind, Function)}, an edit of the head that drops a layer. A save of
     *       parts, a whole save, a restore and a deletion of the whole document go ahead; their references then point
     *       at nothing, as references to a deleted document do.</li>
     *   <li>The undo of an agent's work leaves a document alone when it would take away an object, or a layer the
     *       guard names, that another document still refers to, and tells the person which documents those are.
     *       Documents that the same undo moves to the trash do not count.</li>
     *   <li>A later guard of the same kind replaces an earlier one.</li>
     *   <li>The target names the object by its id alone, so a reference keeps an object of that id on any layer of
     *       the document; stable ids made by {@link StableIds#next()} do not repeat in practice.</li>
     *   <li>The guard is a safeguard against accidental deletion, not a lock. It reads the references as they stand
     *       when the delete is checked; a save of a referring document that commits at the same moment may add its
     *       reference just after the check, and the delete then goes ahead.</li>
     * </ul>
     *
     * @param kind  an object kind added with {@link #withObjects(PartKind, ObjectRule)} or {@link #withKind(PartKind)}
     * @param guard the reference kind whose references keep an object
     * @return a copy with the guard
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the document type does not store {@code kind}, or it holds no objects
     */
    @NotNull
    @Contract("_, _ -> new")
    public DocumentParts<T, H> withGuard(@NotNull final PartKind<? extends ObjectBucket<?>> kind,
                                         @NotNull final ReferenceKind guard) {
        return this.guarded(kind, guard, null);
    }

    /**
     * Guards the objects of a kind as {@link #withGuard(PartKind, ReferenceKind)} does, and the layers that hold them
     * too.
     *
     * <p>A document whose head lists its layers loses every object of a layer when the layer leaves the head, although
     * no object is deleted on its own. With the layers named here, an edit that saves a head without a layer is refused
     * with the problem {@code edit-refused} while a document the person sees refers to an object of that layer; the
     * refusal names those documents. References that the dropped layers' own objects hold do not count.
     * A whole save and a restore go ahead, as for objects: a person who brings back an earlier state chose it.
     * For a head that names its layers by id, that is {@code .withGuard(PINS, pin, SceneHead::pinLayers)}.
     *
     * @param kind   an object kind added with {@link #withObjects(PartKind, ObjectRule)} or
     *               {@link #withKind(PartKind)}
     * @param guard  the reference kind whose references keep an object
     * @param layers returns the ids of the layers a head lists that hold objects of {@code kind}
     * @return a copy with the guard
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the document type does not store {@code kind}, or it holds no objects
     * @see #layersOf(String, JsonNode)
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public DocumentParts<T, H> withGuard(@NotNull final PartKind<? extends ObjectBucket<?>> kind,
                                         @NotNull final ReferenceKind guard,
                                         @NotNull final Function<H, Set<String>> layers) {
        return this.guarded(kind, guard, Objects.requireNonNull(layers, "layers"));
    }

    /**
     * Returns the layers of an object kind a stored head lists.
     *
     * <p>Parison calls this before it stores a head; a module does not need to.
     *
     * @param kind the part kind's name
     * @param head the head in the current data version
     * @return the layer ids, or empty if the kind's guard names no layers, the head does not decode or the module
     *         fails, which is logged
     * @throws NullPointerException if an argument is {@code null}
     * @see #withGuard(PartKind, ReferenceKind, Function)
     */
    @NotNull
    public Optional<Set<String>> layersOf(@NotNull final String kind, @NotNull final JsonNode head) {
        Objects.requireNonNull(head, "head");
        if (!(this.rules.get(Objects.requireNonNull(kind, "kind") + GUARD) instanceof final Guard guard)
                || guard.layers() == null) {
            return Optional.empty();
        }
        // The rules are kept without the head's type; only withGuard adds a guard, for this declaration's head.
        @SuppressWarnings("unchecked")
        final Function<H, Set<String>> layers = (Function<H, Set<String>>) guard.layers();
        try {
            return this.headCodec.parse(JsonNodeOps.INSTANCE, head).result().map(layers).map(Set::copyOf);
        } catch (final RuntimeException failed) {
            LOG.log(System.Logger.Level.WARNING, () -> "The layers of the kind " + kind + " could not be read from a "
                    + "head, so layers in use are not kept", failed);
            return Optional.empty();
        }
    }

    /**
     * Returns a copy that names the layers a head lists, of every kind, whose content lies in parts, with their kinds.
     *
     * <p>A layer that leaves the head takes what it holds with it, although its parts stay stored: whatever reads
     * the document whole sees only the layers its head lists, and an undo that brings the layer back brings its
     * content back too. A layer that keeps its id but changes its kind loses what it holds the same way, since the
     * document reads its parts as the new kind. A generic change of values by an agent, which edits the head by path
     * and knows nothing of the module's rules for layers, is therefore refused when it would drop one of the layers
     * named here or change its kind; the agent removes a layer with the module's own tool instead, which keeps those
     * rules. A head whose layers cannot be read refuses such a change too. Edits by people and by the module's own
     * tools are not affected. For a scene whose layers are fixed:
     * {@snippet lang=java id=withLayers :
     * final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
     *         .withKind(SceneParts.TILES)
     *         .withKind(SceneParts.PINS)
     *         .withLayers(head -> Map.of("ground", "tiles", "markers", "pins"));
     * }
     *
     * <p>A later call replaces an earlier one.
     *
     * @param layers returns every layer a head lists, by id, with its kind; two kinds are the same when they are
     *               {@linkplain Object#equals(Object) equal}; a pure function, called on any thread
     * @return a copy that names the layers
     * @throws NullPointerException if {@code layers} is {@code null}
     * @see #layersOf(JsonNode)
     */
    @NotNull
    @Contract("_ -> new")
    public DocumentParts<T, H> withLayers(@NotNull final Function<H, ? extends Map<String, ?>> layers) {
        return this.withRule(LAYERS, Objects.requireNonNull(layers, "layers"));
    }

    /**
     * Tells whether this declaration names the layers its heads list, through {@link #withLayers(Function)}.
     *
     * @return {@code true} if it does
     */
    public boolean namesLayers() {
        return this.rules.get(LAYERS) instanceof Function<?, ?>;
    }

    /**
     * Returns every layer a stored head lists with its kind, as {@link #withLayers(Function)} names them.
     *
     * <p>Parison calls this before it applies an agent's generic change of a head; a module does not need to.
     *
     * @param head the head in the current data version
     * @return the kinds by layer id, or empty if the declaration names no layers, the head does not decode or the
     *         module fails, which is logged; {@link #namesLayers()} tells the first case from the others
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @NotNull
    public Optional<Map<String, Object>> layersOf(@NotNull final JsonNode head) {
        Objects.requireNonNull(head, "head");
        if (!(this.rules.get(LAYERS) instanceof final Function<?, ?> named)) {
            return Optional.empty();
        }
        // Only withLayers keeps a function under this key, for this declaration's head.
        @SuppressWarnings("unchecked")
        final Function<H, ? extends Map<String, ?>> layers = (Function<H, ? extends Map<String, ?>>) named;
        try {
            return this.headCodec.parse(JsonNodeOps.INSTANCE, head).result().map(layers)
                    .map(Map::<String, Object>copyOf);
        } catch (final RuntimeException failed) {
            LOG.log(System.Logger.Level.WARNING, () -> "The layers could not be read from a head, so an agent's "
                    + "change of it is refused", failed);
            return Optional.empty();
        }
    }

    /**
     * Returns a copy with a rule that an agent's generic change of a head has to pass.
     *
     * <p>An agent that changes values by path edits the head without the module's tools, and so without the rules
     * those tools keep beyond the head's codec: which settings a person's lock protects, say. The rule sees the head
     * before and after such a change, both decoded, and returns the sentence that tells the agent why the change is
     * refused, or empty to let it through. Edits by people and by the module's own tools are not affected; a tool
     * that shares the rule calls it itself. For a scene that an agent may only grow:
     * {@snippet lang=java id=withAgentHeadRule :
     * final DocumentParts<Scene, SceneHead> parts = DocumentParts.of(SceneHead.class, Scene::split, Scene::assemble)
     *         .withKind(SceneParts.TILES)
     *         .withAgentHeadRule((before, after) -> after.width() < before.width()
     *                 || after.height() < before.height()
     *                 ? Optional.of("The scene only grows; a person shrinks it in the editor.") : Optional.empty());
     * }
     *
     * <p>A later call replaces an earlier one.
     *
     * @param rule returns the sentence of a refusal for the head before and after a change, or empty to accept it;
     *             a pure function, called on any thread; a rule that throws refuses the change
     * @return a copy with the rule
     * @throws NullPointerException if {@code rule} is {@code null}
     * @see #checkAgentHead(JsonNode, JsonNode)
     */
    @NotNull
    @Contract("_ -> new")
    public DocumentParts<T, H> withAgentHeadRule(@NotNull final BiFunction<H, H, Optional<String>> rule) {
        return this.withRule(AGENT_HEAD, Objects.requireNonNull(rule, "rule"));
    }

    /**
     * Checks an agent's generic change of a head against the rule {@link #withAgentHeadRule(BiFunction)} names.
     *
     * <p>Parison calls this before it applies such a change; a module does not need to. The check fails closed:
     * a head that does not decode, or a rule that throws or answers {@code null}, refuses the change.
     *
     * @param before the stored head in the current data version
     * @param after  the head the change would store
     * @return the sentence of the refusal, or empty if the change passes or the declaration names no rule
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<String> checkAgentHead(@NotNull final JsonNode before, @NotNull final JsonNode after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        if (!(this.rules.get(AGENT_HEAD) instanceof final BiFunction<?, ?, ?> named)) {
            return Optional.empty();
        }
        // Only withAgentHeadRule keeps a function of two heads under this key, for this declaration's head.
        @SuppressWarnings("unchecked")
        final BiFunction<H, H, Optional<String>> rule = (BiFunction<H, H, Optional<String>>) named;
        final Optional<H> was = this.headCodec.parse(JsonNodeOps.INSTANCE, before).result();
        final Optional<H> now = this.headCodec.parse(JsonNodeOps.INSTANCE, after).result();
        if (was.isEmpty() || now.isEmpty()) {
            return Optional.of("The head " + (was.isEmpty() ? "as stored" : "after the change") + " cannot be read, "
                    + "so the module's rules for it cannot be checked.");
        }
        final Optional<String> reason;
        try {
            reason = rule.apply(was.get(), now.get());
        } catch (final RuntimeException failed) {
            LOG.log(System.Logger.Level.WARNING, () -> "A module's rule for an agent's change of a head failed, so "
                    + "the change is refused", failed);
            return Optional.of("The module could not check the change of the head.");
        }
        if (reason == null) {
            return Optional.of("The module refuses the change of the head.");
        }
        return reason.map(text -> text.isBlank() ? "The module refuses the change of the head." : text);
    }

    /**
     * Adds a guard.
     *
     * @param kind   the object kind
     * @param guard  the reference kind
     * @param layers returns the layers a head lists, or {@code null} if layers are not guarded
     * @return a copy with the guard
     */
    @NotNull
    private DocumentParts<T, H> guarded(@NotNull final PartKind<? extends ObjectBucket<?>> kind,
                                        @NotNull final ReferenceKind guard,
                                        @Nullable final Function<H, Set<String>> layers) {
        Objects.requireNonNull(guard, "guard");
        Objects.requireNonNull(kind, "kind");
        if (!kind.equals(this.kinds.get(kind.name())) || !ObjectSet.isObjectKind(kind)) {
            throw new IllegalArgumentException(kind + " is no object kind the document type stores; add it with "
                    + "withObjects(kind, rule) first");
        }
        return this.withRule(kind.name() + GUARD, new Guard(guard, layers));
    }

    /**
     * Returns the reference kind that guards the objects of a kind.
     *
     * @param kind the part kind's name
     * @return the guard, or empty if the objects of the kind are not guarded
     * @throws NullPointerException if {@code kind} is {@code null}
     * @see #withGuard(PartKind, ReferenceKind)
     */
    @NotNull
    public Optional<ReferenceKind> guardOf(@NotNull final String kind) {
        return this.rules.get(Objects.requireNonNull(kind, "kind") + GUARD) instanceof final Guard guard
                ? Optional.of(guard.kind()) : Optional.empty();
    }

    /**
     * Checks a live edit of a grid with the rule of its kind.
     *
     * <p>Parison calls this before it applies a live edit; a module does not need to.
     *
     * @param head the stored head in the current data version
     * @param kind the name of the grid kind
     * @param edit the edit
     * @return empty to accept; else the reason: {@code invalid-head} if the head does not decode, {@code refused} if
     *         the rule throws or returns a reason of another form, else the rule's reason
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("unchecked")
    public Optional<String> checkGrid(@NotNull final JsonNode head,
                                      @NotNull final String kind,
                                      @NotNull final GridEdit edit) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(edit, "edit");
        final Object rule = this.rules.get(Objects.requireNonNull(kind, "kind"));
        if (!(rule instanceof GridRule<?>)) {
            return Optional.empty();
        }
        final H decoded = this.headCodec.parse(JsonNodeOps.INSTANCE, head).result().orElse(null);
        if (decoded == null) {
            return Optional.of("invalid-head");
        }
        return reasonOf(() -> ((GridRule<? super H>) rule).check(decoded, edit));
    }

    /**
     * Checks a live edit of an object with the rule of its kind.
     *
     * <p>Parison calls this before it applies a live edit; a module does not need to. The objects are decoded with
     * the kind's codec.
     *
     * @param head   the stored head in the current data version
     * @param kind   the name of the object kind
     * @param layer  the layer
     * @param id     the object's id
     * @param before the object as stored, or {@code null} for a creation
     * @param after  the object as it would be stored, or {@code null} for a deletion
     * @return empty to accept; else the reason: {@code invalid-head} if the head does not decode, {@code invalid} if
     *         an object does not decode, {@code refused} if the rule throws or returns a reason of another form, else
     *         the rule's reason
     * @throws NullPointerException     if {@code head}, {@code kind}, {@code layer} or {@code id} is {@code null}
     * @throws IllegalArgumentException if neither object is present
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Optional<String> checkObject(@NotNull final JsonNode head,
                                        @NotNull final String kind,
                                        @NotNull final String layer,
                                        @NotNull final String id,
                                        @Nullable final JsonNode before,
                                        @Nullable final JsonNode after) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(id, "id");
        if (before == null && after == null) {
            throw new IllegalArgumentException("An object edit has the object before, after, or both");
        }
        final Object rule = this.rules.get(Objects.requireNonNull(kind, "kind"));
        final PartKind<?> partKind = this.kinds.get(kind);
        if (!(rule instanceof ObjectRule<?, ?>) || partKind == null) {
            return Optional.empty();
        }
        final H decoded = this.headCodec.parse(JsonNodeOps.INSTANCE, head).result().orElse(null);
        if (decoded == null) {
            return Optional.of("invalid-head");
        }
        final Anchored old = before == null ? null : decodeObject(partKind, id, before);
        final Anchored now = after == null ? null : decodeObject(partKind, id, after);
        if ((before != null && old == null) || (after != null && now == null)) {
            return Optional.of("invalid");
        }
        return reasonOf(() -> ((ObjectRule) rule).check(decoded, new ObjectEdit<>(layer, id, old, now)));
    }

    /**
     * Returns the kinds, in the order they were added.
     *
     * @return the kinds
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<PartKind<?>> kinds() {
        return List.copyOf(this.kinds.values());
    }

    /**
     * Returns the kind of a name.
     *
     * @param name the kind name, the first segment of a key
     * @return the kind, or empty if none of that name was added
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<PartKind<?>> kind(@NotNull final String name) {
        return Optional.ofNullable(this.kinds.get(Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns the codec of the head.
     *
     * @return the head codec
     */
    @NotNull
    @Contract(pure = true)
    public Codec<H> headCodec() {
        return this.headCodec;
    }

    /**
     * Splits a document value into its head and parts, with the checks of the contract.
     *
     * @param content the document value
     * @return the head and parts
     * @throws NullPointerException     if {@code content} is {@code null}
     * @throws IllegalStateException    if the split function returns {@code null}
     * @throws IllegalArgumentException if a part is of a kind this declaration has not added
     */
    @NotNull
    public PartedContent<H> split(@NotNull final T content) {
        Objects.requireNonNull(content, "content");
        final PartedContent<H> parted = this.split.apply(content);
        if (parted == null) {
            throw new IllegalStateException("The split function returned null; return the head and the parts");
        }
        for (final PartKey key : parted.keys()) {
            final PartKind<?> kind = parted.kindOf(key).orElseThrow();
            if (!kind.equals(this.kinds.get(kind.name()))) {
                throw new IllegalArgumentException("The part " + key + " is of kind " + kind + ", which the document "
                        + "type does not store; add it with withKind(...)");
            }
        }
        return parted;
    }

    /**
     * Assembles a document value from its head and parts, with the checks of the contract.
     *
     * @param content the head and parts
     * @return the document value
     * @throws NullPointerException  if {@code content} is {@code null}
     * @throws IllegalStateException if the assemble function returns {@code null}
     */
    @NotNull
    public T assemble(@NotNull final PartedContent<H> content) {
        Objects.requireNonNull(content, "content");
        final T value = this.assemble.apply(content);
        if (value == null) {
            throw new IllegalStateException("The assemble function returned null; return the document value");
        }
        return value;
    }

    /**
     * Returns the codec of the whole form: the head under {@value #HEAD}, the parts under {@value #PARTS}.
     *
     * <p>Encoding splits the value and encodes each piece with its codec; decoding decodes each piece and assembles
     * the value. The codec encodes top-level values only: a non-empty prefix fails encoding.
     *
     * @return the codec of the whole form
     */
    @NotNull
    @Contract(pure = true)
    public Codec<T> wholeCodec() {
        return new WholeCodec();
    }

    /**
     * Encodes a document value in the whole form as JSON.
     *
     * @param content the document value
     * @return the whole form, or the error of a codec, a split that fails, or a part of an unknown kind
     * @throws NullPointerException if {@code content} is {@code null}
     */
    @NotNull
    public DataResult<JsonNode> toJson(@NotNull final T content) {
        Objects.requireNonNull(content, "content");
        final PartedContent<H> parted;
        try {
            parted = this.split(content);
        } catch (final RuntimeException exception) {
            return DataResult.error("The document could not be split into parts: " + exception.getMessage());
        }
        final DataResult<JsonNode> head = this.headCodec.encodeStart(JsonNodeOps.INSTANCE, parted.head());
        if (head.isError()) {
            return head;
        }
        final ObjectNode whole = JsonNodeFactory.instance.objectNode();
        whole.set(HEAD, head.result().orElseThrow());
        final ObjectNode parts = whole.putObject(PARTS);
        for (final PartKey key : parted.keys()) {
            final DataResult<JsonNode> part = encodePart(parted, key);
            if (part.isError()) {
                return part;
            }
            parts.set(key.value(), part.result().orElseThrow());
        }
        return DataResult.success(whole);
    }

    /**
     * Decodes a document value from its whole form as JSON.
     *
     * @param whole the whole form
     * @return the document value, or the error of a codec, a malformed form, a bad key or an unknown kind
     * @throws NullPointerException if {@code whole} is {@code null}
     */
    @NotNull
    public DataResult<T> fromJson(@NotNull final JsonNode whole) {
        Objects.requireNonNull(whole, "whole");
        if (!whole.isObject() || whole.get(HEAD) == null) {
            return DataResult.error("A document stored in parts is an object with its head under \"" + HEAD
                    + "\" and its parts under \"" + PARTS + "\"");
        }
        final DataResult<H> head = this.headCodec.parse(JsonNodeOps.INSTANCE, whole.get(HEAD));
        if (head.isError()) {
            return DataResult.error("The head is not valid: " + head.error().orElseThrow());
        }
        final PartedContent.Builder<H> builder = PartedContent.builder(head.result().orElseThrow());
        final JsonNode parts = whole.get(PARTS);
        if (parts != null && !parts.isNull()) {
            if (!parts.isObject()) {
                return DataResult.error("The parts are an object from key to part");
            }
            for (final Map.Entry<String, JsonNode> entry : parts.properties()) {
                final DataResult<?> added = this.addPart(builder, entry.getKey(), entry.getValue());
                if (added.isError()) {
                    return DataResult.error(added.error().orElseThrow());
                }
            }
        }
        try {
            return DataResult.success(this.assemble(builder.build()));
        } catch (final RuntimeException exception) {
            return DataResult.error("The document could not be assembled from its parts: " + exception.getMessage());
        }
    }

    /**
     * Checks a head and returns it in its canonical encoding: decoded with the head codec and encoded again.
     *
     * @param head the head as JSON
     * @return the canonical head, or the codec's error
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @NotNull
    public DataResult<JsonNode> canonicalHead(@NotNull final JsonNode head) {
        Objects.requireNonNull(head, "head");
        return canonical(this.headCodec, head);
    }

    /**
     * Checks a part and returns it in its canonical encoding: decoded with its kind's codec and encoded again.
     *
     * @param key  the part's key
     * @param part the part as JSON
     * @return the canonical part, or the codec's error, or an error naming a kind this declaration has not added
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public DataResult<JsonNode> canonicalPart(@NotNull final PartKey key, @NotNull final JsonNode part) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(part, "part");
        final PartKind<?> kind = this.kinds.get(key.kind());
        if (kind == null) {
            return DataResult.error("The part " + key + " is of the kind \"" + key.kind() + "\", which the document "
                    + "type does not store; its kinds are " + this.kinds.keySet());
        }
        return canonical(kind.codec(), part);
    }

    /**
     * Returns the kinds, for messages.
     *
     * @return for example {@code DocumentParts[kinds=[grid, objects]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "DocumentParts[kinds=" + new ArrayList<>(this.kinds.keySet()) + "]";
    }

    /**
     * Decodes one part of the whole form and adds it to a builder.
     *
     * @param builder the builder
     * @param text    the key text
     * @param json    the part as JSON
     * @return success, or the error of the key, the kind or the codec
     */
    @NotNull
    private DataResult<Boolean> addPart(@NotNull final PartedContent.Builder<H> builder,
                                        @NotNull final String text,
                                        @NotNull final JsonNode json) {
        final String problem = PartKey.problem(text);
        if (problem != null) {
            return DataResult.error("The part key \"" + text + "\" is not valid: " + problem);
        }
        final PartKey key = PartKey.of(text);
        final PartKind<?> kind = this.kinds.get(key.kind());
        if (kind == null) {
            return DataResult.error("The part " + key + " is of the kind \"" + key.kind() + "\", which the document "
                    + "type does not store");
        }
        return add(builder, kind, key, json);
    }

    /**
     * Decodes a part with its kind's codec and adds it to a builder.
     *
     * @param <P>     the Java type of the kind's content
     * @param <H>     the Java type of the head
     * @param builder the builder
     * @param kind    the kind
     * @param key     the key
     * @param json    the part as JSON
     * @return success, or the codec's error naming the part
     */
    @NotNull
    private static <P, H> DataResult<Boolean> add(@NotNull final PartedContent.Builder<H> builder,
                                                  @NotNull final PartKind<P> kind,
                                                  @NotNull final PartKey key,
                                                  @NotNull final JsonNode json) {
        final DataResult<P> value = kind.codec().parse(JsonNodeOps.INSTANCE, json);
        if (value.isError()) {
            return DataResult.error("The part " + key + " is not valid: " + value.error().orElseThrow());
        }
        builder.part(kind, key, value.result().orElseThrow());
        return DataResult.success(Boolean.TRUE);
    }

    /**
     * Encodes one part of split content with its kind's codec.
     *
     * @param parted the split content
     * @param key    the key of the part
     * @return the part as JSON, or the codec's error naming the part
     */
    @NotNull
    private static DataResult<JsonNode> encodePart(@NotNull final PartedContent<?> parted, @NotNull final PartKey key) {
        return encode(parted.kindOf(key).orElseThrow(), parted.value(key).orElseThrow(), key);
    }

    /**
     * Encodes a value with a kind's codec.
     *
     * @param <P>   the Java type of the kind's content
     * @param kind  the kind
     * @param value the value, of the kind's value type
     * @param key   the key, for the message
     * @return the part as JSON, or the codec's error naming the part
     */
    @NotNull
    private static <P> DataResult<JsonNode> encode(@NotNull final PartKind<P> kind,
                                                   @NotNull final Object value,
                                                   @NotNull final PartKey key) {
        final DataResult<JsonNode> encoded = kind.codec().encodeStart(JsonNodeOps.INSTANCE,
                kind.valueType().cast(value));
        return encoded.isError() ? DataResult.error("The part " + key + " could not be encoded: "
                + encoded.error().orElseThrow()) : encoded;
    }

    /**
     * Decodes one object of an object kind with the kind's codec and returns it as its anchor sees it.
     *
     * <p>Parison calls this to file an object into its bucket by the anchor the codec reads, whatever the names of the
     * anchor's fields in the encoded form; a module does not need to.
     *
     * @param kind   the name of the object kind
     * @param id     the object's id
     * @param object the object as JSON
     * @return the decoded object, or empty if the kind is not an object kind or the object does not decode
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<Anchored> anchorOf(@NotNull final String kind,
                                       @NotNull final String id,
                                       @NotNull final JsonNode object) {
        final PartKind<?> partKind = this.kinds.get(Objects.requireNonNull(kind, "kind"));
        if (partKind == null || !ObjectSet.isObjectKind(partKind)) {
            return Optional.empty();
        }
        return Optional.ofNullable(decodeObject(partKind, Objects.requireNonNull(id, "id"),
                Objects.requireNonNull(object, "object")));
    }

    /**
     * Returns a copy with a rule for a kind.
     *
     * @param kind the kind name
     * @param rule the rule
     * @return the copy
     */
    @NotNull
    private DocumentParts<T, H> withRule(@NotNull final String kind, @NotNull final Object rule) {
        final Map<String, Object> copy = new LinkedHashMap<>(this.rules);
        copy.put(kind, rule);
        return new DocumentParts<>(this.headCodec, this.split, this.assemble, new LinkedHashMap<>(this.kinds), copy,
                new LinkedHashMap<>(this.stamps));
    }

    /**
     * Runs a rule and turns what it returns into a reason a client may receive.
     *
     * @param rule runs the rule
     * @return empty to accept, the rule's reason if it has the form of one, else {@code refused}
     */
    @NotNull
    private static Optional<String> reasonOf(@NotNull final Supplier<Optional<String>> rule) {
        final Optional<String> reason;
        try {
            reason = rule.get();
        } catch (final RuntimeException exception) {
            return Optional.of("refused");
        }
        if (reason == null) {
            return Optional.of("refused");
        }
        return reason.map(text -> REASON.matcher(text).matches() ? text : "refused");
    }

    /**
     * Decodes one object with the codec of its kind, by decoding a bucket that holds only it.
     *
     * @param kind the object kind
     * @param id   the object's id
     * @param json the object as JSON
     * @return the object, or {@code null} if it does not decode
     */
    @Nullable
    private static Anchored decodeObject(@NotNull final PartKind<?> kind,
                                         @NotNull final String id,
                                         @NotNull final JsonNode json) {
        final ObjectNode bucket = JsonNodeFactory.instance.objectNode();
        bucket.set(id, json);
        final Object value = kind.codec().parse(JsonNodeOps.INSTANCE, bucket).result().orElse(null);
        return value instanceof ObjectBucket<?> objects ? objects.objects().get(id) : null;
    }

    /**
     * Encodes a head a stamp returned with the head codec.
     *
     * @param <H>   the Java type of the head
     * @param codec the head codec
     * @param head  the head, of the head type unless a stamp returned another
     * @return the head as JSON, or {@code null} if it does not encode
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static <H> JsonNode encodeHead(@NotNull final Codec<H> codec, @NotNull final Object head) {
        try {
            return codec.encodeStart(JsonNodeOps.INSTANCE, (H) head).result().orElse(null);
        } catch (final ClassCastException exception) {
            // A stamp that ignores its type parameters returned a head of another type.
            return null;
        }
    }

    /**
     * Encodes one object with the codec of its kind, by encoding a bucket that holds only it.
     *
     * @param kind   the object kind
     * @param id     the object's id
     * @param object the object, of the kind's object type unless a stamp returned another
     * @return the object as JSON, or {@code null} if it does not encode
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static JsonNode encodeObject(@NotNull final PartKind<?> kind,
                                         @NotNull final String id,
                                         @NotNull final Object object) {
        if (!(object instanceof Anchored anchored)) {
            return null;
        }
        final SortedMap<String, Anchored> one = new TreeMap<>();
        one.put(id, anchored);
        try {
            final Codec<ObjectBucket<Anchored>> codec = (Codec<ObjectBucket<Anchored>>) ((PartKind) kind).codec();
            final JsonNode bucket = codec.encodeStart(JsonNodeOps.INSTANCE, new ObjectBucket<>(one)).result()
                    .orElse(null);
            return bucket == null ? null : bucket.get(id);
        } catch (final ClassCastException exception) {
            // A stamp that ignores its type parameters returned an object of another type than the kind holds.
            return null;
        }
    }

    /**
     * Decodes a value with a codec and encodes it again.
     *
     * @param <A>   the Java type of the value
     * @param codec the codec
     * @param json  the value as JSON
     * @return the canonical encoding, or the codec's error
     */
    @NotNull
    private static <A> DataResult<JsonNode> canonical(@NotNull final Codec<A> codec, @NotNull final JsonNode json) {
        return codec.parse(JsonNodeOps.INSTANCE, json).flatMap(value -> codec.encodeStart(JsonNodeOps.INSTANCE,
                value));
    }

    /**
     * Derives the codec of a record head type.
     *
     * @param <H>      the Java type of the head
     * @param headType the record type
     * @return the derived codec
     * @throws IllegalArgumentException if no codec can be derived
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <H> Codec<H> derive(@NotNull final Class<H> headType) {
        return (Codec<H>) RecordCodecs.derive((Class) headType);
    }

    /**
     * The codec of the whole form, going through JSON for every target format.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class WholeCodec implements Codec<T> {

        /**
         * Creates the codec.
         */
        WholeCodec() {
            // The codec holds no state of its own.
        }

        /**
         * Encodes a document value in the whole form.
         *
         * @param <X>    the target format
         * @param input  the document value
         * @param ops    the target format's operations
         * @param prefix the value to encode into, which must be the format's empty value
         * @return the whole form in the target format, or an error
         */
        @NotNull
        @Override
        public <X> DataResult<X> encode(@NotNull final T input,
                                        @NotNull final DynamicOps<X> ops,
                                        @NotNull final X prefix) {
            if (!prefix.equals(ops.empty())) {
                return DataResult.error("A document stored in parts is encoded only as a top-level value");
            }
            return DocumentParts.this.toJson(input).map(json -> ops.convertTo(JsonNodeOps.INSTANCE, json));
        }

        /**
         * Decodes a document value from its whole form.
         *
         * @param <X>   the source format
         * @param ops   the source format's operations
         * @param input the whole form in the source format
         * @return the document value with the format's empty value as the rest, or an error
         */
        @NotNull
        @Override
        public <X> DataResult<Pair<T, X>> decode(@NotNull final DynamicOps<X> ops, @NotNull final X input) {
            return DocumentParts.this.fromJson(JsonNodeOps.INSTANCE.convertTo(ops, input))
                    .map(value -> Pair.of(value, ops.empty()));
        }
    }

    /**
     * The reference kind that guards a part kind's objects, kept beside the rules.
     *
     * @param kind   the reference kind
     * @param layers returns the layers a head lists, or {@code null} if layers are not guarded
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Guard(@NotNull ReferenceKind kind, @Nullable Function<?, Set<String>> layers) {
    }
}
