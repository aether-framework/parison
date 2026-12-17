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

package de.splatgames.parison.server.platform.mcp.core.change;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.service.PayloadMigrator;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Checks generic changes against a document type's data model before anything is routed or written.
 *
 * <p>The changes are applied to a copy of the document's content as it is now, and the result goes through the type's
 * codec, as every save does: decoded, so the module's rules apply, and encoded again in its canonical form. A change
 * passes when the content decodes and every value it sets is in the canonical result unchanged. That refuses values
 * of the wrong type and values a module's rules refuse, and also changes the codec would silently drop or rewrite:
 * a property the type does not have, a number where the model keeps text. For a document stored in parts the head is
 * checked with the type's head codec; parts are never written by generic changes, and a change that drops a layer
 * the type {@linkplain DocumentParts#withLayers(java.util.function.Function) names} from the head is refused, since
 * the layer would take its content with it past the module's rules: the module's own tools remove layers. A change
 * of a layer's kind counts as a drop, and a head whose layers cannot be read refuses the change. The head after the
 * change also has to pass the type's {@linkplain DocumentParts#withAgentHeadRule(java.util.function.BiFunction) rule
 * for agents}, which keeps what the module's own tools keep, a person's lock on a layer say.
 *
 * <p>The check is advisory for the content it sees: the write itself checks the value each change names as its base
 * and goes through the codec again, so a document changed in between is never written over. A change whose path
 * cannot be written into the copy is left to the write, which refuses it with its own reason.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ModelCheck {

    /**
     * Runs the codec with the payloads of other modules readable.
     */
    @NotNull
    private final PayloadMigrator payloads;

    /**
     * Tells which modules a project uses.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Creates the check.
     *
     * @param payloads runs the codec with the payloads of other modules readable
     * @param projects tells which modules a project uses
     * @throws NullPointerException if an argument is {@code null}
     */
    public ModelCheck(@NotNull final PayloadMigrator payloads, @NotNull final ProjectService projects) {
        this.payloads = Objects.requireNonNull(payloads, "payloads");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Checks changes of one document.
     *
     * @param projectId  the project
     * @param definition the document type's definition
     * @param content    the content as it is now: whole, or {@code {"head": ..., "parts": {}}} for a document
     *                   stored in parts
     * @param changes    the changes, in order
     * @return the sentence of the first problem, or empty if every change fits the model
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<String> check(@NotNull final UUID projectId,
                                  @NotNull final DocumentDefinition<?> definition,
                                  @NotNull final JsonNode content,
                                  @NotNull final List<Change> changes) {
        Objects.requireNonNull(projectId, "projectId");
        final JsonNode changed = content.deepCopy();
        for (final Change change : changes) {
            if (definition.storedInParts() && !within(change.path(), "head")) {
                return Optional.of("Only the head of a document stored in parts changes through paths: "
                        + change.path() + " lies outside /head. Its parts change through the module's own tools.");
            }
            JsonPaths.write(changed, change.path(), change.value());
        }
        final String type = definition.type().id();
        final DataResult<JsonNode> canonical = Objects.requireNonNull(this.payloads.during(module ->
                this.projects.uses(projectId, module.value()), "an agent's change of a " + type, () ->
                definition.storedInParts() ? canonical(Objects.requireNonNull(definition.parts()).headCodec(),
                        changed.path("head")) : canonical(definition.codec(), changed)));
        if (canonical.isError() || canonical.result().isEmpty()) {
            return Optional.of("The change does not fit the data model of " + type + ": "
                    + canonical.error().orElse("the module refuses the content") + ". Nothing was changed.");
        }
        final JsonNode result = canonical.result().get();
        final Optional<String> dropped = dropped(definition, content, result);
        if (dropped.isPresent()) {
            return dropped;
        }
        if (definition.storedInParts()) {
            final Optional<String> ruled = Objects.requireNonNull(definition.parts())
                    .checkAgentHead(content.path("head"), result);
            if (ruled.isPresent()) {
                return Optional.of(ruled.get() + (ruled.get().endsWith("Nothing was changed.") ? ""
                        : " Nothing was changed."));
            }
        }
        for (final Change change : changes) {
            final DocumentPath inModel = definition.storedInParts() ? below(change.path()) : change.path();
            if (inModel.isRoot()) {
                continue;
            }
            final JsonNode kept = JsonPaths.valueAt(result, inModel);
            if (JsonPaths.valueAt(changed, definition.storedInParts() ? change.path() : inModel) != null
                    && !JsonPaths.same(kept, change.value())) {
                return Optional.of("The value at " + change.path() + " is not part of the data model of " + type
                        + ": the module would keep " + (kept == null ? "nothing" : kept.toString()) + " there "
                        + "instead. Nothing was changed.");
            }
        }
        return Optional.empty();
    }

    /**
     * Refuses changes that drop layers of a document stored in parts from its head, or change their kind.
     *
     * <p>A layer that keeps its id under another kind loses what it holds as a dropped one does, so it counts as
     * dropped. The check fails closed: when the type names its layers but they cannot be read from a head, the
     * change is refused, since nothing then shows which layers it would take away.
     *
     * @param definition the document type's definition
     * @param content    the content as it is now
     * @param head       the head after the changes, in its canonical form
     * @return the sentence that names the dropped layers, or empty if none is dropped or the type names no layers
     */
    @NotNull
    private static Optional<String> dropped(@NotNull final DocumentDefinition<?> definition,
                                            @NotNull final JsonNode content,
                                            @NotNull final JsonNode head) {
        final DocumentParts<?, ?> parts = definition.parts();
        if (parts == null || !parts.namesLayers()) {
            return Optional.empty();
        }
        final Optional<Map<String, Object>> before = parts.layersOf(content.path("head"));
        final Optional<Map<String, Object>> after = parts.layersOf(head);
        if (before.isEmpty() || after.isEmpty()) {
            return Optional.of("The layers of the " + definition.type().id() + " cannot be read from its head "
                    + (before.isEmpty() ? "as it is stored" : "after the change") + ", so the change cannot be "
                    + "checked for layers it would take away. Nothing was changed.");
        }
        final Set<String> gone = new TreeSet<>();
        before.get().forEach((id, kind) -> {
            if (!Objects.equals(after.get().get(id), kind)) {
                gone.add(id);
            }
        });
        if (gone.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("The change removes the layer" + (gone.size() == 1 ? " " : "s ") + String.join(", ", gone)
                + " from the head of the " + definition.type().id() + ", or turns " + (gone.size() == 1 ? "it" : "them")
                + " into another kind, which leaves what " + (gone.size() == 1 ? "it holds" : "they hold") + " behind. "
                + "A layer goes with all it holds, so it is removed only through the module's own tools, which keep "
                + "its rules and let a person undo it. Nothing was changed.");
    }

    /**
     * Decodes and encodes content with a codec.
     *
     * @param <T>     the content type
     * @param codec   the codec
     * @param content the content
     * @return the canonical encoding, or the codec's error
     */
    @NotNull
    private static <T> DataResult<JsonNode> canonical(@NotNull final Codec<T> codec, @NotNull final JsonNode content) {
        return codec.parse(JsonNodeOps.INSTANCE, content).flatMap(value -> codec.encodeStart(JsonNodeOps.INSTANCE,
                value));
    }

    /**
     * Tells whether a path starts with a property.
     *
     * @param path the path
     * @param name the property
     * @return {@code true} if its first segment is that property
     */
    private static boolean within(@NotNull final DocumentPath path, @NotNull final String name) {
        return !path.segments().isEmpty() && !path.segments().getFirst().element()
                && path.segments().getFirst().name().equals(name);
    }

    /**
     * Returns a path without its first segment.
     *
     * @param path the path
     * @return the path below its first segment
     */
    @NotNull
    private static DocumentPath below(@NotNull final DocumentPath path) {
        return new DocumentPath(path.segments().subList(1, path.segments().size()));
    }

    /**
     * One change as the check sees it.
     *
     * @param path  the value's path
     * @param value the new value, or {@code null} to remove it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Change(@NotNull DocumentPath path, @Nullable JsonNode value) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Change {
            Objects.requireNonNull(path, "path");
        }
    }
}
