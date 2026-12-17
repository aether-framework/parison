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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Computes, stores and reads the progress and the open work modules report for documents.
 *
 * <p>The progress is stored next to the content in the column {@code progress}, as a compact JSON array of
 * {@code {"kind":"LANGUAGE","id":"ja","done":298,"total":340}} objects in the module's order. A facet that counts by
 * state carries a {@code "breakdown"} object of state names and counts as well; a stored facet without one reads as a
 * facet without breakdown. It is computed whenever
 * {@link DocumentService} writes content, so listing documents never decodes them. A row without stored progress, for
 * example one written before progress existed, is computed once when it is first listed and then stored.
 *
 * <p>The open work, the counts of the document type's work queues, is computed from the same decoded content and stored
 * in the column {@code work} in the form {@link DocumentWork} describes. A row without stored work, for example one
 * written before work existed, gets both values computed when it is first listed.
 *
 * <p>A module's progress and work functions are module code that may fail. A failure is logged and stored as "no
 * progress" or "no work"; it never blocks the change that triggered it, and one failing never costs the other. A
 * single work count that breaks the rules of
 * {@link DocumentSpec#work(java.util.function.Function)} is dropped and logged with
 * the document type, and the document's other counts are stored.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProgressFacet
 */
@Component
public class DocumentProgress {

    /**
     * Logs progress functions that fail.
     */
    private static final Logger LOG = LoggerFactory.getLogger(DocumentProgress.class);

    /**
     * Reads and writes the stored JSON text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The stored form of "no progress".
     */
    static final String NONE = "[]";

    /**
     * Stores the computed progress of older rows.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * The installed modules, for the progress functions.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Migrates older content in memory before its progress is computed.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Creates the component.
     *
     * @param documents stores the computed progress of older rows
     * @param registry  the installed modules
     * @param migrator  migrates older content in memory
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentProgress(@NotNull final DocumentRepository documents,
                            @NotNull final ModuleRegistry registry,
                            @NotNull final DocumentMigrator migrator) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
    }

    /**
     * Computes the stored form of the progress and the open work of content in the current data version.
     *
     * <p>The content is decoded once for both. A failing decode, progress function or work function is logged and
     * gives {@value #NONE} for what it affects.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param content    the canonical content in the current data version
     * @return the progress and the work as compact JSON
     */
    @NotNull
    public <T> Computed compute(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content) {
        if (!definition.reportsProgress() && !definition.reportsWork()) {
            return new Computed(NONE, DocumentWork.NONE);
        }
        final T value;
        try {
            value = definition.codec().parse(JsonNodeOps.INSTANCE, content).getOrThrow(IllegalStateException::new);
        } catch (final RuntimeException exception) {
            LOG.warn("The content of a {} document could not be decoded for its progress and work",
                    definition.type().id(), exception);
            return new Computed(NONE, DocumentWork.NONE);
        }
        String progress = NONE;
        if (definition.reportsProgress()) {
            try {
                progress = write(definition.progressOf(value));
            } catch (final RuntimeException exception) {
                LOG.warn("The progress function of {} failed; the document reports no progress until it is written "
                        + "again", definition.type().id(), exception);
            }
        }
        String work = DocumentWork.NONE;
        if (definition.reportsWork()) {
            try {
                work = DocumentWork.write(definition.workOf(value, problem -> LOG.warn("{}; the count is dropped",
                        problem)));
            } catch (final RuntimeException exception) {
                LOG.warn("The work function of {} failed; the document reports no work until it is written again",
                        definition.type().id(), exception);
            }
        }
        return new Computed(progress, work);
    }

    /**
     * Returns the progress and the open work of a document, computing and storing both if the row lacks one of them,
     * or if its stored work names a queue the document type no longer declares.
     *
     * <p>A module that renames or drops a queue in a new version would otherwise leave the counts its older version
     * stored in place until the document is next written; such counts are no one's work any more, so they are
     * computed again with the installed module. A computed count never names an undeclared queue, so this happens
     * once per document.
     *
     * <p>The stored values are written with a guarded update that leaves the optimistic lock version alone, so
     * computing them never makes a client's next change fail; if the document changed in the meantime, the computed
     * values are dropped, because the change stored its own.
     *
     * @param document the document
     * @return the facets and counts in the module's order; empty if the type reports none, its module is not
     *         installed, or the content cannot be read
     */
    @NotNull
    @Transactional
    public Report of(@NotNull final DocumentEntity document) {
        final Optional<List<ProgressFacet>> storedProgress = Optional.ofNullable(document.progress())
                .flatMap(DocumentProgress::read);
        final Optional<List<WorkCount>> storedWork = Optional.ofNullable(document.work()).flatMap(DocumentWork::read);
        final Optional<DocumentDefinition<?>> definition = this.definition(document);
        if (storedProgress.isPresent() && storedWork.isPresent()
                && (definition.isEmpty() || declaresAll(definition.get(), storedWork.get()))) {
            return new Report(storedProgress.get(), storedWork.get());
        }
        if (definition.isEmpty() || definition.get().storedInParts()) {
            // A type stored in parts reports neither, and its content column holds only the head.
            return new Report(storedProgress.orElse(List.of()), storedWork.orElse(List.of()));
        }
        final int current = definition.get().currentVersion().getVersion();
        if (document.dataVersion() > current) {
            return new Report(List.of(), List.of());
        }
        final Computed computed;
        try {
            final JsonNode content = MAPPER.readTree(document.content());
            computed = this.compute(definition.get(), document.dataVersion() < current
                    ? this.migrator.migrate(definition.get(), content, document.dataVersion()) : content);
        } catch (final RuntimeException exception) {
            LOG.warn("Computing the progress and work of document {} failed", document.id(), exception);
            return new Report(storedProgress.orElse(List.of()), storedWork.orElse(List.of()));
        }
        this.documents.storeMeasures(document.id(), document.version(), computed.progress(), computed.work());
        return new Report(read(computed.progress()).orElse(List.of()),
                DocumentWork.read(computed.work()).orElse(List.of()));
    }

    /**
     * Tells whether every stored count names a queue the document type declares now.
     *
     * @param definition the document type as the installed module defines it
     * @param work       the stored counts
     * @return {@code true} if no count names a queue the type does not declare
     */
    private static boolean declaresAll(@NotNull final DocumentDefinition<?> definition,
                                       @NotNull final List<WorkCount> work) {
        return work.stream().allMatch(count -> definition.workQueues().stream()
                .anyMatch(queue -> queue.id().equals(count.queue())));
    }

    /**
     * Returns the definition of a document's type, if its module is installed.
     *
     * @param document the document
     * @return the definition, or empty if the module or the type is not installed
     */
    @NotNull
    private Optional<DocumentDefinition<?>> definition(@NotNull final DocumentEntity document) {
        if (!ModuleId.isValid(document.moduleId())) {
            return Optional.empty();
        }
        return this.registry.find(ModuleId.of(document.moduleId()))
                .flatMap(module -> Objects.requireNonNull(module.definition()).documents().stream()
                        .filter(type -> type.type().name().equals(document.typeName())).findFirst());
    }

    /**
     * The stored forms of a document's progress and open work, as {@link #compute(DocumentDefinition, JsonNode)}
     * returns them.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param progress the progress as compact JSON
     * @param work     the open work as compact JSON, in the form of {@link DocumentWork}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Computed(@NotNull String progress, @NotNull String work) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Computed {
            Objects.requireNonNull(progress, "progress");
            Objects.requireNonNull(work, "work");
        }
    }

    /**
     * What a module reports for a document: its progress and its open work.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param progress the facets in the module's order
     * @param work     the counts above 0 in the module's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Report(@NotNull @Unmodifiable List<ProgressFacet> progress,
                         @NotNull @Unmodifiable List<WorkCount> work) {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component is {@code null} or contains {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Report {
            progress = List.copyOf(Objects.requireNonNull(progress, "progress"));
            work = List.copyOf(Objects.requireNonNull(work, "work"));
        }
    }

    /**
     * Writes facets in the stored form.
     *
     * @param facets the facets
     * @return the compact JSON array
     */
    @NotNull
    static String write(@NotNull final List<ProgressFacet> facets) {
        final ArrayNode array = MAPPER.createArrayNode();
        for (final ProgressFacet facet : facets) {
            final ObjectNode node = array.addObject();
            node.put("kind", facet.kind().name());
            node.put("id", facet.id());
            node.put("done", facet.done());
            node.put("total", facet.total());
            if (facet.hasBreakdown()) {
                final ObjectNode breakdown = node.putObject("breakdown");
                facet.breakdown().forEach((state, count) -> breakdown.put(state.name(), count.intValue()));
            }
        }
        return MAPPER.writeValueAsString(array);
    }

    /**
     * Reads facets from the stored form.
     *
     * @param stored the compact JSON array
     * @return the facets, or empty if the text is not a valid stored form, which makes the caller compute it anew
     */
    @NotNull
    static Optional<List<ProgressFacet>> read(@NotNull final String stored) {
        try {
            final JsonNode tree = MAPPER.readTree(stored);
            if (!tree.isArray()) {
                return Optional.empty();
            }
            final List<ProgressFacet> facets = new ArrayList<>();
            for (final JsonNode node : tree) {
                facets.add(new ProgressFacet(ProgressFacet.Kind.valueOf(text(node, "kind")), text(node, "id"),
                        count(node, "done"), count(node, "total"), breakdown(node)));
            }
            return Optional.of(List.copyOf(facets));
        } catch (final JacksonException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /**
     * Returns the breakdown of a stored facet.
     *
     * @param node the facet object
     * @return the counts by state; empty if the facet has no breakdown
     * @throws IllegalArgumentException if the breakdown is not an object, names an unknown state or holds a count
     *                                  that is not an int
     */
    @NotNull
    private static Map<ProgressState, Integer> breakdown(@NotNull final JsonNode node) {
        final JsonNode stored = node.get("breakdown");
        if (stored == null || stored.isNull()) {
            return Map.of();
        }
        if (!stored.isObject()) {
            throw new IllegalArgumentException("The stored progress has a breakdown that is not an object");
        }
        final Map<ProgressState, Integer> counts = new EnumMap<>(ProgressState.class);
        for (final Map.Entry<String, JsonNode> entry : stored.properties()) {
            if (!entry.getValue().isInt()) {
                throw new IllegalArgumentException("The stored progress has no count for " + entry.getKey());
            }
            counts.put(ProgressState.valueOf(entry.getKey()), entry.getValue().intValue());
        }
        return counts;
    }

    /**
     * Returns a text field of a stored facet.
     *
     * @param node  the facet object
     * @param field the field name
     * @return the text
     * @throws IllegalArgumentException if the field is missing or not text
     */
    @NotNull
    private static String text(@NotNull final JsonNode node, @NotNull final String field) {
        final JsonNode value = node.get(field);
        if (value == null || !value.isString()) {
            throw new IllegalArgumentException("The stored progress has no text " + field);
        }
        return value.stringValue();
    }

    /**
     * Returns a count field of a stored facet.
     *
     * @param node  the facet object
     * @param field the field name
     * @return the count
     * @throws IllegalArgumentException if the field is missing or not an int
     */
    private static int count(@NotNull final JsonNode node, @NotNull final String field) {
        final JsonNode value = node.get(field);
        if (value == null || !value.isInt()) {
            throw new IllegalArgumentException("The stored progress has no count " + field);
        }
        return value.intValue();
    }
}
