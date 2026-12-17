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

package de.splatgames.parison.server.platform.mcp.core;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.FormatCharacters;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What every core tool needs: the projects the agent reaches, the project an argument names, and the shape of answers.
 *
 * <h2>Answers</h2>
 * A result is structured JSON and the same JSON as text, with invisible format characters in values escaped in the
 * text only ({@link FormatCharacters}); the values themselves are never changed, so a value an agent read is the base
 * its next change names. A refusal is a result with a sentence the model can act on, never an exception.
 *
 * <h2>Projects</h2>
 * An argument names a project by its id or its exact name, regardless of case; only projects the connection reaches
 * now count, and one it does not reach reads exactly as one that does not exist.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CoreContext {

    /**
     * The argument that names the project.
     */
    @NotNull
    public static final String PROJECT = "project";

    /**
     * Tells which projects an agent reaches and with what access.
     */
    @NotNull
    private final HostToolRegistry tools;

    /**
     * Finds where documents lie.
     */
    @NotNull
    private final ToolQueries queries;

    /**
     * The server's address, for links people open.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes JSON.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * The hourly change limit of each connection.
     */
    @NotNull
    private final CallBudgets budgets;

    /**
     * Creates the context.
     *
     * @param tools    tells which projects an agent reaches and with what access
     * @param queries  finds where documents lie
     * @param settings the server's address, for links people open
     * @param json     writes JSON
     * @param budgets  the hourly change limit of each connection
     * @throws NullPointerException if an argument is {@code null}
     */
    public CoreContext(@NotNull final HostToolRegistry tools,
                       @NotNull final ToolQueries queries,
                       @NotNull final ServerSettings settings,
                       @NotNull final JsonMapper json,
                       @NotNull final CallBudgets budgets) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.queries = Objects.requireNonNull(queries, "queries");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.json = Objects.requireNonNull(json, "json");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
    }

    /**
     * Takes the changes of a write from the agent's hourly change limit, before anything is written.
     *
     * @param call    the call of an agent
     * @param changes how many changes the write makes
     * @return empty if they fit and were counted, else the refusal to return, which says that nothing was changed
     * @throws NullPointerException if {@code call} is {@code null} or the call is not an agent's
     */
    @NotNull
    public Optional<ToolOutcome> takeWrites(@NotNull final CoreToolCall call, final int changes) {
        return this.budgets.takeWrites(Objects.requireNonNull(call.actor().agent()).connectionId(), changes)
                .map(CoreContext::refused);
    }

    /**
     * Returns the projects an agent reaches now.
     *
     * @param actor the agent and its person
     * @return the projects, in the order of the grant
     * @throws NullPointerException if {@code actor} is {@code null}
     */
    @NotNull
    public List<ProjectReach> reach(@NotNull final Actor actor) {
        return this.tools.reach(actor);
    }

    /**
     * Finds the project a call's {@value #PROJECT} argument names.
     *
     * @param call the call
     * @return the project, or empty if the argument names no project the call may work in
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public Optional<ProjectReach> project(@NotNull final CoreToolCall call) {
        final JsonNode named = call.arguments().get(PROJECT);
        if (named == null || !named.isString() || named.asString().isBlank()) {
            return Optional.empty();
        }
        final String wanted = named.asString().strip();
        final List<ProjectReach> reached = this.reach(call.actor()).stream()
                .filter(project -> call.projects().contains(project.projectId())).toList();
        for (final ProjectReach project : reached) {
            if (project.projectId().toString().equalsIgnoreCase(wanted)) {
                return Optional.of(project);
            }
        }
        final List<ProjectReach> byName = reached.stream()
                .filter(project -> project.name().equalsIgnoreCase(wanted)).toList();
        return byName.size() == 1 ? Optional.of(byName.getFirst()) : Optional.empty();
    }

    /**
     * Finds a document of a project that the agent may read.
     *
     * @param project  the project as the agent reaches it
     * @param document the document's id
     * @return where it lies, or empty if it does not exist or the agent may not read it; both read the same
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<DocumentPlace> readable(@NotNull final ProjectReach project, @NotNull final UUID document) {
        final DocumentPlace place = this.queries.places(project.projectId(), List.of(document)).get(document);
        return place != null && project.access().may(Action.READ, place) ? Optional.of(place) : Optional.empty();
    }

    /**
     * Finds which of several documents an agent may read in a project, with one query for all of them.
     *
     * @param project   the project
     * @param documents the documents
     * @return the place of each named document of the project that the agent may read, by id; the others are absent
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    public Map<UUID, DocumentPlace> readable(@NotNull final ProjectReach project,
                                             @NotNull final Collection<UUID> documents) {
        final Map<UUID, DocumentPlace> readable = new HashMap<>();
        this.queries.places(project.projectId(), documents).forEach((id, place) -> {
            if (project.access().may(Action.READ, place)) {
                readable.put(id, place);
            }
        });
        return readable;
    }

    /**
     * Returns the refusal for a document that does not exist or that the agent may not read; both read the same.
     *
     * @param document the document as the agent named it
     * @return the refusal
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    public static ToolOutcome noDocument(@NotNull final String document) {
        return refused("There is no document " + Objects.requireNonNull(document, "document") + " in this project "
                + "that this agent may read; documents_read lists them.");
    }

    /**
     * Returns the refusal for a project argument that names no project the call may work in.
     *
     * @param call the call
     * @return the refusal, naming the projects it may work in
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public ToolOutcome noProject(@NotNull final CoreToolCall call) {
        final List<String> names = new ArrayList<>();
        for (final ProjectReach project : this.reach(call.actor())) {
            if (call.projects().contains(project.projectId())) {
                names.add(project.name() + " (" + project.projectId() + ")");
            }
        }
        return refused("There is no project " + call.arguments().path(PROJECT) + " this agent may work in. It may "
                + "work in: " + (names.isEmpty() ? "none" : String.join("; ", names)) + ". Name a project by its id "
                + "when two have the same name.");
    }

    /**
     * Returns a successful answer.
     *
     * @param structured the result
     * @return the answer
     * @throws NullPointerException if {@code structured} is {@code null}
     */
    @NotNull
    public ToolOutcome answer(@NotNull final JsonNode structured) {
        return this.answer(structured, EditCount.NONE);
    }

    /**
     * Returns a successful answer of a call that wrote.
     *
     * @param structured the result
     * @param edits      what became of the call's edits
     * @return the answer
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ToolOutcome answer(@NotNull final JsonNode structured, @NotNull final EditCount edits) {
        return new ToolOutcome(false, structured, FormatCharacters.escaped(this.json.writeValueAsString(structured)),
                edits);
    }

    /**
     * Returns a refusal.
     *
     * @param sentence what the model reads: what went wrong and what to do
     * @return the answer
     * @throws NullPointerException if {@code sentence} is {@code null}
     */
    @NotNull
    public static ToolOutcome refused(@NotNull final String sentence) {
        return new ToolOutcome(true, null, Objects.requireNonNull(sentence, "sentence"), EditCount.NONE);
    }

    /**
     * Turns a refusal of a service into a sentence for the model.
     *
     * @param refused the refusal
     * @return the answer
     * @throws NullPointerException if {@code refused} is {@code null}
     */
    @NotNull
    public static ToolOutcome refused(@NotNull final ApiException refused) {
        return refused(Objects.requireNonNullElse(refused.getMessage(), "Parison refused the request ("
                + refused.status().value() + ")."));
    }

    /**
     * Returns the link a person opens to see a document in Parison.
     *
     * @param project  the project's id
     * @param document the document's id
     * @return the link, or {@code null} while the server's address is not set
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public String link(@NotNull final UUID project, @NotNull final UUID document) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(document, "document");
        return this.settings.publicUrl().map(url -> {
            final String base = url.toString();
            return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/projects/" + project
                    + "/documents/" + document;
        }).orElse(null);
    }

    /**
     * Returns the JSON mapper of the server.
     *
     * @return the mapper
     */
    @NotNull
    public JsonMapper json() {
        return this.json;
    }

    /**
     * Reads an optional text argument.
     *
     * @param call the call
     * @param name the argument's name
     * @return the text, or {@code null} if absent or blank
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String text(@NotNull final CoreToolCall call, @NotNull final String name) {
        final JsonNode value = call.arguments().get(Objects.requireNonNull(name, "name"));
        return value == null || !value.isString() || value.asString().isBlank() ? null : value.asString().strip();
    }

    /**
     * Reads an optional id argument.
     *
     * @param call the call
     * @param name the argument's name
     * @return the id, or empty if absent or no id
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Optional<UUID> id(@NotNull final CoreToolCall call, @NotNull final String name) {
        final String text = text(call, name);
        if (text == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(text));
        } catch (final IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }
}
