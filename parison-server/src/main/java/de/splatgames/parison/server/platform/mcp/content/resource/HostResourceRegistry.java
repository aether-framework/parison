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

package de.splatgames.parison.server.platform.mcp.content.resource;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceUri;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.platform.mcp.content.ContentCalls;
import de.splatgames.parison.server.platform.mcp.content.ListedResource;
import de.splatgames.parison.server.platform.mcp.content.RegisteredResourceTemplate;
import de.splatgames.parison.server.platform.mcp.content.ResourcePage;
import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import de.splatgames.parison.server.platform.mcp.content.ResourceRegistry;
import de.splatgames.parison.server.platform.mcp.content.cursor.CursorSeal;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentResources;
import de.splatgames.parison.server.platform.mcp.tool.HostToolRegistry;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure;
import de.splatgames.parison.server.platform.modules.agent.content.ModuleResource;
import de.splatgames.parison.server.platform.modules.agent.content.ModuleResources;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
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

/**
 * The resources agents read: every document they may read, as JSON and in each export format of its type, and the
 * resources modules declare.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Everything is computed per request for the agent: the projects its connection reaches now
 *       ({@link HostToolRegistry#reach(Actor)}), in each the modules it may see and the documents its effective access
 *       lets it read. A revoked connection, a narrowed grant or a lost role shows on the next request.</li>
 *   <li>A resource the agent may not read reads exactly as one that does not exist: {@code There is no resource
 *       <address>}. Module resources pass through {@link ModuleResources}, whose providers see only readable documents.
 *       </li>
 *   <li>The list comes in pages of {@value #PAGE}, documents of the first reached project first, then its module
 *       resources, then the next project. A cursor is sealed to the person and connection with {@link CursorSeal}: it
 *       opens for nobody else and not after a restart.</li>
 *   <li>A module whose provider fails lists nothing and reads as failing; the failure is logged against it and never
 *       hides the other resources.</li>
 * </ul>
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class HostResourceRegistry implements ResourceRegistry {

    /**
     * The resources one page of the list holds.
     */
    public static final int PAGE = 100;

    /**
     * The most values one completion answers.
     */
    public static final int MAX_COMPLETIONS = 100;

    /**
     * The protocol method of a read, as the call log names it.
     */
    @NotNull
    public static final String READ = "resources/read";

    /**
     * The kind of list the cursors of this registry belong to.
     */
    @NotNull
    private static final String KIND = "resources";

    /**
     * Logs modules whose resources fail.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(HostResourceRegistry.class);

    /**
     * Tells which projects an agent reaches and with what access.
     */
    @NotNull
    private final HostToolRegistry reach;

    /**
     * Lists and reads documents' resources.
     */
    @NotNull
    private final DocumentResources documents;

    /**
     * Lists and reads modules' resources.
     */
    @NotNull
    private final ModuleResources modules;

    /**
     * Seals cursors.
     */
    @NotNull
    private final CursorSeal cursors;

    /**
     * Logs reads.
     */
    @NotNull
    private final ContentCalls log;

    /**
     * Keeps one read within the most characters an answer may have.
     */
    @NotNull
    private final CallBudgets budgets;

    /**
     * Creates the registry.
     *
     * @param reach     tells which projects an agent reaches and with what access
     * @param documents lists and reads documents' resources
     * @param modules   lists and reads modules' resources
     * @param cursors   seals cursors
     * @param log       logs reads
     * @param budgets   keeps one read within the most characters an answer may have
     * @throws NullPointerException if an argument is {@code null}
     */
    public HostResourceRegistry(@NotNull final HostToolRegistry reach,
                                @NotNull final DocumentResources documents,
                                @NotNull final ModuleResources modules,
                                @NotNull final CursorSeal cursors,
                                @NotNull final ContentCalls log,
                                @NotNull final CallBudgets budgets) {
        this.reach = Objects.requireNonNull(reach, "reach");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.modules = Objects.requireNonNull(modules, "modules");
        this.cursors = Objects.requireNonNull(cursors, "cursors");
        this.log = Objects.requireNonNull(log, "log");
        this.budgets = Objects.requireNonNull(budgets, "budgets");
    }

    /**
     * Lists the address templates: a document as JSON and in a format, and every resource of a module the agent sees
     * in some project it reaches.
     *
     * @param actor the agent and its person
     * @return the templates, sorted by address; none for an agent that reaches no project
     * @throws NullPointerException if {@code actor} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<RegisteredResourceTemplate> templates(@NotNull final Actor actor) {
        final List<ProjectReach> reached = this.reach.reach(actor);
        if (reached.isEmpty()) {
            return List.of();
        }
        final Set<ModuleId> visible = new LinkedHashSet<>();
        reached.forEach(project -> project.modules().forEach(module -> visible.add(ModuleId.of(module))));
        final List<RegisteredResourceTemplate> templates = new ArrayList<>();
        templates.add(new RegisteredResourceTemplate(DocumentAddress.JSON_TEMPLATE, "document",
                DocumentResources.JSON, null));
        templates.add(new RegisteredResourceTemplate(DocumentAddress.FORMAT_TEMPLATE, "document-format",
                "application/octet-stream", null));
        for (final ModuleResource resource : this.modules.declared(visible)) {
            templates.add(new RegisteredResourceTemplate(resource.uriTemplate(), resource.name(),
                    resource.mimeType(), resource.moduleId()));
        }
        templates.sort(Comparator.comparing(RegisteredResourceTemplate::uriTemplate));
        return List.copyOf(templates);
    }

    /**
     * Describes a template for a client: its title and what it is, as people read it.
     *
     * @param actor    the agent and its person
     * @param template the template
     * @return the title and description
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Described describe(@NotNull final Actor actor, @NotNull final RegisteredResourceTemplate template) {
        Objects.requireNonNull(actor, "actor");
        if (template.moduleId() == null) {
            return DocumentAddress.JSON_TEMPLATE.equals(template.uriTemplate())
                    ? new Described("Document", "A document of a project as JSON, exactly as Parison stores it; "
                    + "pending suggestions are not part of it.")
                    : new Described("Document in a format", "A document written in one of its type's export "
                    + "formats; a format that writes several files lists them, each with its own address.");
        }
        return this.modules.declared(Set.of(ModuleId.of(template.moduleId()))).stream()
                .filter(resource -> resource.uriTemplate().equals(template.uriTemplate())).findFirst()
                .map(resource -> new Described(resource.title(), resource.description()))
                .orElse(new Described(template.name(), template.name()));
    }

    /**
     * Lists one page of the resources an agent may read.
     *
     * @param actor  the agent and its person
     * @param cursor the cursor of the page, or {@code null} for the first
     * @return the page
     * @throws NullPointerException     if {@code actor} is {@code null}
     * @throws IllegalArgumentException if the cursor is not one this server gave this agent for this list
     */
    @NotNull
    @Override
    public ResourcePage list(@NotNull final Actor actor, @Nullable final String cursor) {
        final int start = this.cursors.open(actor, KIND, cursor).map(HostResourceRegistry::offset).orElse(0);
        final List<ListedResource> all = this.all(actor);
        if (start > all.size()) {
            throw new IllegalArgumentException("Unknown cursor; start again without one");
        }
        final int end = Math.min(all.size(), start + PAGE);
        return new ResourcePage(all.subList(start, end), end < all.size()
                ? this.cursors.seal(actor, KIND, Integer.toString(end)) : null);
    }

    /**
     * Lists every resource an agent may read, in the order of the pages.
     *
     * @param actor the agent and its person
     * @return the resources
     */
    @NotNull
    @Unmodifiable
    public List<ListedResource> all(@NotNull final Actor actor) {
        final List<ListedResource> all = new ArrayList<>();
        for (final ProjectReach project : this.reach.reach(actor)) {
            all.addAll(this.documents.list(actor, project));
            final List<ResourceEntry> entries;
            try {
                entries = this.modules.list(project.access(), actor, project.projectId());
            } catch (final ModuleCodeFailure failed) {
                LOG.warn("The resources of the module {} could not be listed for an agent", failed.moduleId(),
                        failed);
                continue;
            }
            for (final ResourceEntry entry : entries) {
                all.add(new ListedResource(URI.create(entry.uri().value()), entry.name(), entry.mimeType()));
            }
        }
        return List.copyOf(all);
    }

    /**
     * Reads one resource for an agent.
     *
     * @param actor the agent and its person
     * @param uri   the resource's address
     * @return the content
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if there is no such resource the agent may read, which reads exactly as a
     *                                  missing one, or the resource cannot be read as one, or it is larger than one
     *                                  answer may be ({@link CallBudgets#oversized}); the message then asks the agent
     *                                  to narrow its request
     * @throws ModuleCodeFailure        if a module's provider fails
     */
    @NotNull
    @Override
    public ResourceRead read(@NotNull final Actor actor, @NotNull final URI uri) {
        final Instant started = this.log.start();
        final String text = uri.toString();
        UUID project = null;
        String outcome = "unknown";
        try {
            final Optional<DocumentAddress> document = DocumentAddress.parse(text);
            final ResourceRead read;
            if (document.isPresent()) {
                project = document.get().project();
                read = this.documents.read(actor, this.project(actor, project, text), document.get());
            } else {
                final ResourceUri module = moduleUri(text);
                project = id(module.project()).orElseThrow(() -> new IllegalArgumentException(
                        DocumentResources.missing(text)));
                read = this.module(actor, this.project(actor, project, text), module);
            }
            final byte[] bytes = read.bytes();
            final long characters = read.text() != null ? read.text().length()
                    : bytes == null ? 0 : (bytes.length + 2L) / 3 * 4;
            final Optional<String> oversized = this.budgets.oversized(characters);
            if (oversized.isPresent()) {
                outcome = "oversized";
                throw new IllegalArgumentException("The resource " + text + " is too large to send. "
                        + oversized.get());
            }
            outcome = "ok";
            return read;
        } catch (final ModuleCodeFailure failed) {
            outcome = "failed";
            throw failed;
        } finally {
            this.log.record(actor, READ, text, project, outcome, started);
        }
    }

    /**
     * Suggests the projects, documents and formats of the core templates; a module's template variables get none.
     *
     * @param actor    the agent and its person
     * @param template the address template
     * @param variable the variable's name
     * @param prefix   what the person typed so far
     * @param known    the values of the other variables already known
     * @return at most {@value #MAX_COMPLETIONS} values: project ids, document ids or format names that start with the
     *         prefix or whose name does, regardless of case
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> complete(@NotNull final Actor actor,
                                 @NotNull final String template,
                                 @NotNull final String variable,
                                 @NotNull final String prefix,
                                 @NotNull final Map<String, String> known) {
        Objects.requireNonNull(template, "template");
        final String lower = prefix.toLowerCase(Locale.ROOT);
        final List<ProjectReach> reached = this.reach.reach(actor);
        final List<String> values = new ArrayList<>();
        if ("project".equals(variable)) {
            for (final ProjectReach project : reached) {
                if (project.projectId().toString().startsWith(lower)
                        || project.name().toLowerCase(Locale.ROOT).startsWith(lower)) {
                    values.add(project.projectId().toString());
                }
            }
            return cut(values);
        }
        final boolean core = DocumentAddress.JSON_TEMPLATE.equals(template)
                || DocumentAddress.FORMAT_TEMPLATE.equals(template);
        final Optional<ProjectReach> project = Optional.ofNullable(known.get("project"))
                .flatMap(HostResourceRegistry::id)
                .flatMap(id -> reached.stream().filter(found -> found.projectId().equals(id)).findFirst());
        if (!core || project.isEmpty()) {
            return List.of();
        }
        if ("document".equals(variable)) {
            for (final DocumentEntity document : this.documents.readable(actor, project.get())) {
                if (document.id().toString().startsWith(lower)
                        || document.name().toLowerCase(Locale.ROOT).startsWith(lower)) {
                    values.add(document.id().toString());
                }
            }
        } else if ("format".equals(variable)) {
            Optional.ofNullable(known.get("document")).flatMap(HostResourceRegistry::id).ifPresent(document ->
                    this.documents.formats(actor, project.get(), document).stream()
                            .filter(name -> name.startsWith(lower)).forEach(values::add));
        }
        return cut(values);
    }

    /**
     * Reads a module's resource.
     *
     * @param actor   the agent and its person
     * @param project the project as the agent reaches it
     * @param uri     the address
     * @return the content
     * @throws IllegalArgumentException if there is no such resource the agent may read
     */
    @NotNull
    private ResourceRead module(@NotNull final Actor actor,
                                @NotNull final ProjectReach project,
                                @NotNull final ResourceUri uri) {
        final ResourceContent content;
        try {
            content = this.modules.read(project.access(), actor, uri);
        } catch (final ToolFailure refused) {
            throw new IllegalArgumentException(Objects.requireNonNullElse(refused.getMessage(),
                    DocumentResources.missing(uri.value())), refused);
        }
        final String text = content.text();
        return text != null ? new ResourceRead(URI.create(uri.value()), content.mimeType(), text, null)
                : new ResourceRead(URI.create(uri.value()), content.mimeType(), null,
                Objects.requireNonNull(content.bytes(), "bytes"));
    }

    /**
     * Finds a project the agent reaches.
     *
     * @param actor   the agent and its person
     * @param project the project's id
     * @param uri     the address asked for, for the refusal
     * @return the project
     * @throws IllegalArgumentException if the agent does not reach it, worded as a missing resource
     */
    @NotNull
    private ProjectReach project(@NotNull final Actor actor, @NotNull final UUID project, @NotNull final String uri) {
        return this.reach.reach(actor).stream().filter(found -> found.projectId().equals(project)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(DocumentResources.missing(uri)));
    }

    /**
     * Reads a module resource's address.
     *
     * @param text the address
     * @return the address
     * @throws IllegalArgumentException if the text is no address of a module's resource, worded as a missing one
     */
    @NotNull
    private static ResourceUri moduleUri(@NotNull final String text) {
        try {
            final ResourceUri uri = new ResourceUri(text);
            if (uri.module().isEmpty()) {
                throw new IllegalArgumentException(DocumentResources.missing(text));
            }
            return uri;
        } catch (final IllegalArgumentException malformed) {
            throw new IllegalArgumentException(DocumentResources.missing(text), malformed);
        }
    }

    /**
     * Reads an id.
     *
     * @param text the text
     * @return the id, or empty if the text is none
     */
    @NotNull
    private static Optional<UUID> id(@NotNull final String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (final IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    /**
     * Reads the offset a cursor holds.
     *
     * @param position the position text
     * @return the offset
     * @throws IllegalArgumentException if it is no offset
     */
    private static int offset(@NotNull final String position) {
        try {
            final int offset = Integer.parseInt(position);
            if (offset < 0) {
                throw new IllegalArgumentException("Unknown cursor; start again without one");
            }
            return offset;
        } catch (final NumberFormatException malformed) {
            throw new IllegalArgumentException("Unknown cursor; start again without one", malformed);
        }
    }

    /**
     * Keeps at most {@value #MAX_COMPLETIONS} values.
     *
     * @param values the values
     * @return the first of them
     */
    @NotNull
    @Unmodifiable
    private static List<String> cut(@NotNull final List<String> values) {
        return List.copyOf(values.subList(0, Math.min(values.size(), MAX_COMPLETIONS)));
    }

    /**
     * A template's title and description, as people read them.
     *
     * @param title       the title
     * @param description what it is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Described(@NotNull String title, @NotNull String description) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Described {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(description, "description");
        }
    }
}
