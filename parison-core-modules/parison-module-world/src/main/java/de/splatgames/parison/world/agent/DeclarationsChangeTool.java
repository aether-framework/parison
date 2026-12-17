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


package de.splatgames.parison.world.agent;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.world.api.agent.ChangeDeclarations;
import de.splatgames.parison.world.api.agent.ChangedDeclarations;
import de.splatgames.parison.world.api.settings.WorldSettings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Replaces the declared flags, the declared variables or both.
 *
 * <p>Each list is given whole together with the list it replaces exactly as read; a list changed since then refuses
 * the whole call. A declaration with an empty id gets a new id. The new settings must be valid as a whole, with unique
 * ids and keys and values that fit their types, or nothing is written. The edit replaces each list against the list
 * it replaces, so a concurrent change of the same list is refused by Parison as well.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DeclarationsChangeTool implements ToolProvider<ChangeDeclarations, ChangedDeclarations> {

    /**
     * Reads JSON text an agent sends.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Creates the tool.
     */
    DeclarationsChangeTool() {
    }

    /**
     * Checks and makes the change.
     *
     * @param call the call
     * @return one sentence per added, changed or removed declaration
     * @throws ToolFailure if the caller may read no world or a list cannot be replaced; nothing is written then
     */
    @NotNull
    @Override
    public ToolResult<ChangedDeclarations> call(@NotNull final ToolCall<ChangeDeclarations> call)
            throws ToolFailure {
        final ChangeDeclarations input = call.input();
        final ProjectDocument<WorldSettings> document = WorldAgent.world(call);
        final JsonNode before = WorldAgent.encode(document.content());
        final ObjectNode after = (ObjectNode) before.deepCopy();
        final List<String> wrong = new ArrayList<>();
        replace(after, "flags", "flag", input.flags(), input.replacesFlags(), wrong);
        replace(after, "variables", "variable", input.variables(), input.replacesVariables(), wrong);
        if (wrong.isEmpty()) {
            final DataResult<WorldSettings> decoded = WorldAgent.decode(after);
            if (decoded.isError()) {
                wrong.add("the declarations are not valid: " + decoded.error().orElse("unknown reason"));
            }
        }
        if (!wrong.isEmpty()) {
            throw new ToolFailure("Nothing was written: " + String.join("; ", wrong));
        }
        final List<String> changes = new ArrayList<>();
        final DocumentRef world = DocumentRef.of(document.id());
        for (final String list : List.of("flags", "variables")) {
            if (!before.path(list).equals(after.path(list))) {
                call.edits().set(world, DocumentPath.ROOT.property(list), before.get(list), after.get(list));
                describe(list.equals("flags") ? "flag" : "variable", before.path(list), after.path(list), changes);
            }
        }
        if (changes.isEmpty()) {
            changes.add("Nothing was changed: the declarations given are the ones stored.");
        }
        return ToolResult.of(new ChangedDeclarations(changes), call.edits());
    }

    /**
     * Replaces one list in the stored JSON, after checking what it replaces.
     *
     * @param json     the stored JSON; changed in place
     * @param list     the list's property, {@code flags} or {@code variables}
     * @param what     what one entry is, for the sentences
     * @param value    the new list as JSON text, if it changes
     * @param replaces the list it replaces as JSON text
     * @param wrong    receives what cannot be changed
     */
    private static void replace(@NotNull final ObjectNode json, @NotNull final String list,
                                @NotNull final String what, @NotNull final Optional<String> value,
                                @NotNull final Optional<String> replaces, @NotNull final List<String> wrong) {
        if (value.isEmpty()) {
            return;
        }
        final JsonNode read = replaces.map(text -> parse(text, "replaces of the " + list, wrong)).orElse(null);
        final JsonNode stored = json.path(list);
        if (read == null || !read.equals(stored)) {
            if (replaces.isEmpty() || read != null) {
                wrong.add("the " + list + " changed since you read them, or you did not name the " + list
                        + " you replace; read them again with world__state_read");
            }
            return;
        }
        final JsonNode parsed = parse(value.get(), "the " + list, wrong);
        if (parsed == null) {
            return;
        }
        if (!(parsed instanceof ArrayNode array)) {
            wrong.add("the " + list + " must be a JSON array");
            return;
        }
        for (final JsonNode entry : array) {
            if (!(entry instanceof ObjectNode object)) {
                wrong.add("every " + what + " must be a JSON object");
                return;
            }
            if (object.path("id").asString("").isEmpty()) {
                object.put("id", StableIds.next());
            }
        }
        json.set(list, array);
    }

    /**
     * Reads JSON text an agent sent.
     *
     * @param text  the text
     * @param what  what the text is, for the refusal
     * @param wrong receives the reason when the text is no JSON
     * @return the JSON, or {@code null}
     */
    @Nullable
    private static JsonNode parse(@NotNull final String text, @NotNull final String what,
                                  @NotNull final List<String> wrong) {
        try {
            return JSON.readTree(text);
        } catch (final JacksonException failure) {
            wrong.add(what + " is no JSON text: " + failure.getOriginalMessage());
            return null;
        }
    }

    /**
     * Says in words what changed in one list.
     *
     * @param what    what one entry is
     * @param before  the list as stored
     * @param after   the list after the change
     * @param changes receives one sentence per added, changed or removed entry
     */
    private static void describe(@NotNull final String what, @NotNull final JsonNode before,
                                 @NotNull final JsonNode after, @NotNull final List<String> changes) {
        final Map<String, JsonNode> old = byId(before);
        final Map<String, JsonNode> now = byId(after);
        for (final Map.Entry<String, JsonNode> entry : now.entrySet()) {
            final JsonNode was = old.get(entry.getKey());
            final String key = entry.getValue().path("key").asString("");
            if (was == null) {
                changes.add("Added the " + what + " " + key + " (id " + entry.getKey() + ").");
            } else if (!was.equals(entry.getValue())) {
                final String former = was.path("key").asString("");
                changes.add(former.equals(key) ? "Changed the " + what + " " + key + "."
                        : "Renamed the " + what + " " + former + " to " + key + "; conditions keep reading it by "
                        + "its id.");
            }
        }
        for (final Map.Entry<String, JsonNode> entry : old.entrySet()) {
            if (!now.containsKey(entry.getKey())) {
                changes.add("Removed the " + what + " " + entry.getValue().path("key").asString("")
                        + "; conditions that read it now find nothing.");
            }
        }
    }

    /**
     * Indexes a list's entries by id.
     *
     * @param list the list
     * @return the entries by id, in order
     */
    @NotNull
    private static Map<String, JsonNode> byId(@NotNull final JsonNode list) {
        final Map<String, JsonNode> entries = new LinkedHashMap<>();
        for (final JsonNode entry : list) {
            entries.put(entry.path("id").asString(""), entry);
        }
        return entries;
    }
}
