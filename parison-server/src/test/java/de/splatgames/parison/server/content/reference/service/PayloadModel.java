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


package de.splatgames.parison.server.content.reference.service;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A model of one document whose items carry payloads of two contributing modules, and the reference rows the index
 * keeps for it.
 *
 * <p>The model knows, without reading any JSON, which references each payload has, which of them its contributor
 * reads in each state, and which rows a payload no contributor reads keeps: those found the last time it was read, or,
 * if it never was or had none, those of the maps of its data that have the core's shape of a reference. The index
 * under test sees only the stored JSON, the contributors and the rows it stored before; {@link #check()} compares the
 * two.
 *
 * <p>Payload types: {@link #SPOT} in data versions 1 and 2 (version 2 renamed {@code title} to {@code name}), and
 * {@link #MARK}, which can hold spots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PayloadModel {

    /**
     * A payload type with two data versions.
     */
    static final PayloadType SPOT = PayloadType.of(ModuleId.of("acme.spot"), "spot");

    /**
     * A payload type that holds payloads itself.
     */
    static final PayloadType MARK = PayloadType.of(ModuleId.of("acme.mark"), "mark");

    /**
     * The run's choices.
     */
    @NotNull
    private final ChaosRun run;

    /**
     * The items of the document.
     */
    @NotNull
    final List<Item> items = new ArrayList<>();

    /**
     * The state of each contributor.
     */
    @NotNull
    final Map<PayloadType, Mode> modes = new HashMap<>();

    /**
     * The rows the index stored.
     */
    @NotNull
    List<ReferenceStore.Row> store = List.of();

    /**
     * Numbers the payloads, so no two have equal data.
     */
    private int counter;

    /**
     * Creates an empty model with both contributors absent.
     *
     * @param run the run's choices
     */
    PayloadModel(@NotNull final ChaosRun run) {
        this.run = run;
        this.modes.put(SPOT, Mode.ABSENT);
        this.modes.put(MARK, Mode.ABSENT);
    }

    /**
     * The state of a contributor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Mode {
        /**
         * Not installed.
         */
        ABSENT,
        /**
         * Installed in the newest version.
         */
        CURRENT,
        /**
         * Installed in an older version: a spot reads version 1 only.
         */
        OLDER,
        /**
         * Installed, but its codec decodes nothing.
         */
        FAILING,
        /**
         * Installed, but reading throws.
         */
        THROWING
    }

    /**
     * One item of the document.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Item {

        /**
         * The item's id.
         */
        @NotNull
        String id;

        /**
         * The item's image, if any.
         */
        @Nullable
        AssetRef image;

        /**
         * The payloads on the item.
         */
        @NotNull
        final List<Load> aspects = new ArrayList<>();

        /**
         * Creates an item.
         *
         * @param id its id
         */
        Item(@NotNull final String id) {
            this.id = id;
        }
    }

    /**
     * One payload in the model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Load {

        /**
         * Its type.
         */
        @NotNull
        final PayloadType type;

        /**
         * Its data version.
         */
        int version;

        /**
         * Its name; unique, so no two payloads have equal data.
         */
        @NotNull
        String name;

        /**
         * The file references: a spot's sprites, or a mark's icon (at most one).
         */
        @NotNull
        final List<AssetRef> files = new ArrayList<>();

        /**
         * A spot's home document, if any.
         */
        @Nullable
        DocumentRef home;

        /**
         * A spot's free note; a single entry under {@code document} has a reference's shape.
         */
        @NotNull
        final Map<String, String> note = new LinkedHashMap<>();

        /**
         * A mark's spots.
         */
        @NotNull
        final List<Load> inner = new ArrayList<>();

        /**
         * The rows the payload keeps while nobody reads it; {@code null} until it was indexed.
         */
        @Nullable
        List<Expected> last;

        /**
         * Creates a payload.
         *
         * @param type    its type
         * @param version its data version
         * @param name    its name
         */
        Load(@NotNull final PayloadType type, final int version, @NotNull final String name) {
            this.type = type;
            this.version = version;
            this.name = name;
        }
    }

    /**
     * A row as the model expects it, with the plain pointer in the stored content.
     *
     * @param pointer  the pointer
     * @param kind     the reference kind
     * @param target   the target id
     * @param revision the pinned revision
     * @param type     the outermost payload type, or {@code null} for the host's own row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Expected(@NotNull String pointer, @NotNull String kind, @NotNull String target,
                    @Nullable Integer revision, @Nullable PayloadType type) {

        /**
         * Returns the row with a pointer prefix and a type.
         *
         * @param prefix the prefix
         * @param outer  the type
         * @return the row
         */
        @NotNull
        Expected under(@NotNull final String prefix, @Nullable final PayloadType outer) {
            return new Expected(prefix + this.pointer, this.kind, this.target, this.revision, outer);
        }
    }

    /**
     * The host's content.
     *
     * @param items its items
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Host(@NotNull List<HostItem> items) {

        /**
         * The codec.
         */
        public static final Codec<Host> CODEC = RecordCodecs.derive(Host.class);
    }

    /**
     * One item of the host's content.
     *
     * @param id      its id
     * @param image   its image
     * @param aspects its payloads
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record HostItem(@NotNull String id, @NotNull Optional<AssetRef> image,
                           @NotNull List<ContributedPayload> aspects) {

        /**
         * The codec.
         */
        public static final Codec<HostItem> CODEC = RecordCodecs.derive(HostItem.class);
    }

    /**
     * A spot in data version 2.
     *
     * @param name    its name
     * @param sprites its sprites
     * @param home    its home
     * @param note    its note
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SpotV2(@NotNull String name, @NotNull List<AssetRef> sprites, @NotNull Optional<DocumentRef> home,
                         @NotNull Map<String, String> note) {

        /**
         * The codec.
         */
        public static final Codec<SpotV2> CODEC = RecordCodecs.derive(SpotV2.class);
    }

    /**
     * A spot in data version 1.
     *
     * @param title   its name
     * @param sprites its sprites
     * @param home    its home
     * @param note    its note
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SpotV1(@NotNull String title, @NotNull List<AssetRef> sprites, @NotNull Optional<DocumentRef> home,
                         @NotNull Map<String, String> note) {

        /**
         * The codec.
         */
        public static final Codec<SpotV1> CODEC = RecordCodecs.derive(SpotV1.class);
    }

    /**
     * A mark, which holds spots.
     *
     * @param label its name
     * @param icon  its icon
     * @param inner its spots
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Mark(@NotNull String label, @NotNull Optional<AssetRef> icon,
                       @NotNull List<ContributedPayload> inner) {

        /**
         * The codec.
         */
        public static final Codec<Mark> CODEC = RecordCodecs.derive(Mark.class);
    }

    /**
     * What a failing contributor's codec expects: a field no payload has.
     *
     * @param never the field
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Never(@NotNull String never) {

        /**
         * The codec.
         */
        public static final Codec<Never> CODEC = RecordCodecs.derive(Never.class);
    }

    /**
     * Returns the contributors in their current states.
     *
     * @return reads payloads as the contributors in {@link #modes} do
     */
    @NotNull
    PayloadRows.Contributors contributors() {
        return payload -> {
            final Mode mode = this.modes.getOrDefault(payload.type(), Mode.ABSENT);
            return switch (mode) {
                case ABSENT -> null;
                case THROWING -> throw new IllegalStateException("the contributor broke");
                case FAILING -> new PayloadRows.Reading(Never.CODEC, payload.data(), false);
                case CURRENT, OLDER -> {
                    if (payload.type().equals(MARK)) {
                        yield new PayloadRows.Reading(Mark.CODEC, payload.data(), false);
                    }
                    final int version = payload.version().getVersion();
                    if (mode == Mode.OLDER) {
                        yield version == 1 ? new PayloadRows.Reading(SpotV1.CODEC, payload.data(), false) : null;
                    }
                    if (version == 2) {
                        yield new PayloadRows.Reading(SpotV2.CODEC, payload.data(), false);
                    }
                    final ObjectNode migrated = (ObjectNode) payload.data().deepCopy();
                    final JsonNode title = migrated.remove("title");
                    final ObjectNode renamed = migrated.objectNode().set("name", title);
                    renamed.setAll(migrated);
                    yield new PayloadRows.Reading(SpotV2.CODEC, renamed, true);
                }
            };
        };
    }

    /**
     * Tells whether a payload's contributor reads it now.
     *
     * @param load the payload
     * @return {@code true} if it does
     */
    boolean readable(@NotNull final Load load) {
        return switch (this.modes.getOrDefault(load.type, Mode.ABSENT)) {
            case CURRENT -> true;
            case OLDER -> load.type.equals(MARK) || load.version == 1;
            default -> false;
        };
    }

    /**
     * Returns a new payload with random references.
     *
     * @param depth how many marks it is inside
     * @return the payload
     */
    @NotNull
    Load randomLoad(final int depth) {
        final boolean mark = depth == 0 && this.run.chance(0.35);
        final Load load = new Load(mark ? MARK : SPOT, mark ? 1 : 1 + this.run.below(2), "p" + this.counter++);
        if (mark) {
            if (this.run.chance(0.7)) {
                load.files.add(this.randomFile());
            }
            for (int index = this.run.below(3); index > 0; index--) {
                load.inner.add(this.randomLoad(depth + 1));
            }
            return load;
        }
        for (int index = this.run.below(3); index > 0; index--) {
            load.files.add(this.randomFile());
        }
        if (this.run.chance(0.5)) {
            load.home = new DocumentRef(new UUID(this.run.next(), this.run.next()).toString());
        }
        switch (this.run.below(4)) {
            case 0 -> load.note.put("document", "n" + this.run.below(1000));
            case 1 -> load.note.put("a", "b");
            case 2 -> {
                load.note.put("document", "x");
                load.note.put("b", "y");
            }
            default -> {
            }
        }
        return load;
    }

    /**
     * Returns a new item with random payloads.
     *
     * @return the item
     */
    @NotNull
    Item randomItem() {
        final Item item = new Item("i" + this.counter++);
        if (this.run.chance(0.5)) {
            item.image = this.randomFile();
        }
        for (int index = this.run.below(4); index > 0; index--) {
            item.aspects.add(this.randomLoad(0));
        }
        return item;
    }

    /**
     * Returns a reference to a new file, pinned or not.
     *
     * @return the reference
     */
    @NotNull
    AssetRef randomFile() {
        final UUID id = new UUID(this.run.next(), this.run.next());
        return this.run.chance(0.4) ? new AssetRef(id, 1 + this.run.below(5)) : AssetRef.of(id);
    }

    /**
     * Encodes the document as the store keeps it.
     *
     * @return the content
     */
    @NotNull
    JsonNode content() {
        final List<HostItem> encoded = new ArrayList<>();
        for (final Item item : this.items) {
            encoded.add(new HostItem(item.id, Optional.ofNullable(item.image),
                    item.aspects.stream().map(PayloadModel::encode).toList()));
        }
        return Host.CODEC.encodeStart(JsonNodeOps.INSTANCE, new Host(encoded)).result().orElseThrow();
    }

    /**
     * Encodes one payload.
     *
     * @param load the payload
     * @return the stored payload
     */
    @NotNull
    static ContributedPayload encode(@NotNull final Load load) {
        final JsonNode data;
        if (load.type.equals(MARK)) {
            data = Mark.CODEC.encodeStart(JsonNodeOps.INSTANCE, new Mark(load.name,
                    load.files.stream().findFirst(), load.inner.stream().map(PayloadModel::encode).toList()))
                    .result().orElseThrow();
        } else if (load.version == 2) {
            data = SpotV2.CODEC.encodeStart(JsonNodeOps.INSTANCE, new SpotV2(load.name, List.copyOf(load.files),
                    Optional.ofNullable(load.home), new LinkedHashMap<>(load.note))).result().orElseThrow();
        } else {
            data = SpotV1.CODEC.encodeStart(JsonNodeOps.INSTANCE, new SpotV1(load.name, List.copyOf(load.files),
                    Optional.ofNullable(load.home), new LinkedHashMap<>(load.note))).result().orElseThrow();
        }
        return new ContributedPayload(load.type, new DataVersion(load.version), data);
    }

    /**
     * Indexes the document as the reference index does: the host's own references, then those of its payloads, with
     * the rows stored before as the payloads' last rows.
     */
    void index() {
        final JsonNode content = this.content();
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        for (final FoundReference found : References.find(Host.CODEC, content).result().orElseThrow()) {
            rows.add(new ReferenceStore.Row(ReferenceIndex.WHOLE, found.path(), found.kind(), found.target(),
                    found.revision()));
        }
        final List<ReferenceStore.Row> before = this.store;
        rows.addAll(PayloadRows.rows(ReferenceIndex.WHOLE, Host.CODEC, content, this.contributors(), () -> before));
        this.store = List.copyOf(rows);
    }

    /**
     * Indexes the document and checks the rows: they are what the model expects, each points at its target in the
     * stored content, and indexing again without a change stores the same rows.
     */
    void indexAndCheck() {
        this.index();
        this.check();
        final List<String> first = this.store.stream().map(ReferenceStore.Row::toString).sorted().toList();
        this.index();
        final List<String> again = this.store.stream().map(ReferenceStore.Row::toString).sorted().toList();
        this.run.require(first.equals(again), () -> "indexing again changed the rows from " + first + " to " + again);
    }

    /**
     * Checks the stored rows against the model.
     */
    void check() {
        final List<Expected> expected = this.expected();
        final List<Expected> actual = new ArrayList<>();
        final JsonNode content = this.content();
        for (final ReferenceStore.Row row : this.store) {
            final String pointer = PayloadRows.pointerOf(row.path());
            actual.add(new Expected(pointer, row.kind(), row.target(), row.revision(),
                    PayloadRows.typeOf(row.path())));
            final JsonNode at = content.at(pointer);
            final String field = row.kind().equals(ReferenceKind.ASSET.id())
                    ? AssetRef.ASSET_FIELD : DocumentRef.DOCUMENT_FIELD;
            this.run.require(at.isObject() && at.path(field).asString().equals(row.target()),
                    () -> "row " + row + " does not point at its target in " + content);
        }
        final Comparator<Expected> order = Comparator.comparing(Expected::toString);
        final List<Expected> sortedExpected = expected.stream().sorted(order).toList();
        final List<Expected> sortedActual = actual.stream().sorted(order).toList();
        this.run.require(sortedExpected.equals(sortedActual), () -> "rows differ\n expected " + sortedExpected
                + "\n actual   " + sortedActual + "\n modes " + this.modes + "\n content " + content);
    }

    /**
     * Returns the rows the model expects, and records what each payload keeps.
     *
     * @return the rows
     */
    @NotNull
    List<Expected> expected() {
        final List<Expected> rows = new ArrayList<>();
        for (int index = 0; index < this.items.size(); index++) {
            final Item item = this.items.get(index);
            final String prefix = "/items/" + index;
            if (item.image != null) {
                rows.add(file(prefix + "/image", item.image));
            }
            for (int aspect = 0; aspect < item.aspects.size(); aspect++) {
                final Load load = item.aspects.get(aspect);
                for (final Expected row : this.rowsOf(load)) {
                    rows.add(row.under(prefix + "/aspects/" + aspect, load.type));
                }
            }
        }
        return rows;
    }

    /**
     * Returns the rows of one payload, relative to its map: what its contributor finds when it reads it, else what
     * it kept.
     *
     * @param load the payload
     * @return the rows
     */
    @NotNull
    private List<Expected> rowsOf(@NotNull final Load load) {
        if (!this.readable(load)) {
            if (load.last == null || load.last.isEmpty()) {
                load.last = shape(load);
            }
            return load.last;
        }
        final List<Expected> rows = new ArrayList<>();
        if (load.type.equals(MARK)) {
            if (!load.files.isEmpty()) {
                rows.add(file("/data/icon", load.files.getFirst()));
            }
            for (int index = 0; index < load.inner.size(); index++) {
                for (final Expected row : this.rowsOf(load.inner.get(index))) {
                    rows.add(row.under("/data/inner/" + index, null));
                }
            }
        } else {
            for (int index = 0; index < load.files.size(); index++) {
                rows.add(file("/data/sprites/" + index, load.files.get(index)));
            }
            if (load.home != null) {
                rows.add(new Expected("/data/home", ReferenceKind.DOCUMENT.id(), load.home.id(), null, null));
            }
        }
        load.last = List.copyOf(rows);
        return load.last;
    }

    /**
     * Returns the rows of the maps of a payload's data that have the core's shape of a reference.
     *
     * @param load the payload
     * @return the rows, relative to its map
     */
    @NotNull
    private static List<Expected> shape(@NotNull final Load load) {
        final List<Expected> rows = new ArrayList<>();
        if (load.type.equals(MARK)) {
            if (!load.files.isEmpty()) {
                rows.add(file("/data/icon", load.files.getFirst()));
            }
            for (int index = 0; index < load.inner.size(); index++) {
                for (final Expected row : shape(load.inner.get(index))) {
                    rows.add(row.under("/data/inner/" + index, null));
                }
            }
            return rows;
        }
        for (int index = 0; index < load.files.size(); index++) {
            rows.add(file("/data/sprites/" + index, load.files.get(index)));
        }
        if (load.home != null) {
            rows.add(new Expected("/data/home", ReferenceKind.DOCUMENT.id(), load.home.id(), null, null));
        }
        if (load.note.size() == 1 && load.note.containsKey("document")) {
            rows.add(new Expected("/data/note", ReferenceKind.DOCUMENT.id(), load.note.get("document"), null, null));
        }
        return rows;
    }

    /**
     * Returns the row of a file reference.
     *
     * @param pointer its pointer
     * @param file    the reference
     * @return the row
     */
    @NotNull
    private static Expected file(@NotNull final String pointer, @NotNull final AssetRef file) {
        return new Expected(pointer, ReferenceKind.ASSET.id(), file.asset().toString(), file.revision(), null);
    }

    /**
     * Visits every payload, nested ones included.
     *
     * @param visitor receives each payload
     */
    void eachLoad(@NotNull final Consumer<Load> visitor) {
        final List<Load> open = new ArrayList<>();
        this.items.forEach(item -> open.addAll(item.aspects));
        while (!open.isEmpty()) {
            final Load load = open.removeLast();
            visitor.accept(load);
            open.addAll(load.inner);
        }
    }

    /**
     * Visits every payload a module could edit or migrate now: those on the items, and those inside marks whose
     * contributor reads them.
     *
     * @param visitor receives each payload
     */
    void eachReachable(@NotNull final Consumer<Load> visitor) {
        final List<Load> open = new ArrayList<>();
        this.items.forEach(item -> open.addAll(item.aspects));
        while (!open.isEmpty()) {
            final Load load = open.removeLast();
            visitor.accept(load);
            if (this.readable(load)) {
                open.addAll(load.inner);
            }
        }
    }

    /**
     * Exports the document into an archive and imports it as a new document: every file and document it refers to
     * gets a new id and every pinned revision a new number, the content is re-pointed, and the new document has no
     * rows yet. Checks that the re-pointed content is byte-equal to the model with the new ids.
     */
    void archiveRoundTrip() {
        final JsonNode exported = this.content();
        final Map<UUID, UUID> files = new HashMap<>();
        final Map<UUID, Map<Integer, Integer>> revisions = new HashMap<>();
        final Map<String, String> documents = new HashMap<>();
        final Consumer<AssetRef> plan = file -> {
            files.computeIfAbsent(file.asset(), old -> new UUID(this.run.next(), this.run.next()));
            if (file.revision() != null) {
                revisions.computeIfAbsent(file.asset(), old -> new HashMap<>()).put(file.revision(),
                        file.revision() + 10);
            }
        };
        this.items.stream().map(item -> item.image).filter(Objects::nonNull).forEach(plan);
        this.eachLoad(load -> {
            load.files.forEach(plan);
            if (load.home != null) {
                documents.computeIfAbsent(load.home.id(), old -> new UUID(this.run.next(), this.run.next())
                        .toString());
            }
        });
        final JsonNode imported = exported.deepCopy();
        ReferenceIndex.remap(imported, Host.CODEC, this.contributors(), new ReferenceRemap(files, revisions,
                documents));
        for (final Item item : this.items) {
            if (item.image != null) {
                item.image = moved(item.image, files);
            }
        }
        this.eachLoad(load -> {
            load.files.replaceAll(file -> moved(file, files));
            if (load.home != null) {
                load.home = new DocumentRef(documents.get(load.home.id()));
            }
            load.last = null;
        });
        this.store = List.of();
        final String expected = this.content().toString();
        this.run.require(expected.equals(imported.toString()), () -> "the import changed more than the ids\n expected "
                + expected + "\n imported " + imported + "\n modes " + this.modes);
    }

    /**
     * Returns a file reference with its new id and pin.
     *
     * @param file  the reference
     * @param files the new ids
     * @return the reference
     */
    @NotNull
    private static AssetRef moved(@NotNull final AssetRef file, @NotNull final Map<UUID, UUID> files) {
        return new AssetRef(files.get(file.asset()), file.revision() == null ? null : file.revision() + 10);
    }
}
