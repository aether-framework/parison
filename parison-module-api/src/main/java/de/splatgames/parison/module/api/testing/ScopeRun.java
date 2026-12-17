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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.scope.ScopeResolver;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.tool.internal.GuardTargets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Asks a document type's {@link ScopeResolver} in a test, the way the server asks it for every change.
 *
 * <p>{@link ModuleTester#scopes(de.splatgames.parison.module.api.document.DocumentType)} returns the run of a type
 * that declares a resolver. {@link #assertEveryLeafResolved(Object)} is the check every module with scopes runs on its
 * fixtures: a value no scope covers is a value a narrowed person may change.
 * {@snippet lang=java id=testScopes :
 * final ScopeRun<Glossary> scopes = ModuleTester.of(GlossaryModule.class).scopes(GlossaryModule.GLOSSARY);
 * final ScopeTouch touch = scopes.resolve(
 *         new ScopeTarget.Leaf(DocumentPath.parse("/terms/{sword}/translations/ja")));
 * scopes.assertEveryLeafResolved(glossary, path -> !path.toString().contains("/translations"));
 * }
 *
 * <p>Instances are immutable; the resolver runs on the calling thread.
 *
 * @param <T> the content type of the document type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScopeRun<T> {

    /**
     * The document type's checked declaration.
     */
    @NotNull
    private final DocumentDefinition<T> definition;

    /**
     * The type's resolver.
     */
    @NotNull
    private final ScopeResolver resolver;

    /**
     * The ids of the scopes the module declares, or {@code null} if the run does not know them.
     */
    @Nullable
    @Unmodifiable
    private final Set<String> declared;

    /**
     * Creates a run that does not check the scopes a touch names.
     *
     * @param definition the document type's checked declaration
     * @param resolver   the type's resolver
     */
    ScopeRun(@NotNull final DocumentDefinition<T> definition, @NotNull final ScopeResolver resolver) {
        this.definition = definition;
        this.resolver = resolver;
        this.declared = null;
    }

    /**
     * Creates a run.
     *
     * @param definition the document type's checked declaration
     * @param resolver   the type's resolver
     * @param declared   the ids of the scopes the module declares
     */
    ScopeRun(@NotNull final DocumentDefinition<T> definition,
             @NotNull final ScopeResolver resolver,
             @NotNull final Set<String> declared) {
        this.definition = definition;
        this.resolver = resolver;
        this.declared = Set.copyOf(declared);
    }

    /**
     * Asks the resolver about one target.
     *
     * @param target the place of a change
     * @return the touched values
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws AssertionError       if the resolver throws, returns {@code null}, or reports a scope the module does
     *                              not declare
     */
    @NotNull
    public ScopeTouch resolve(@NotNull final ScopeTarget target) {
        Objects.requireNonNull(target, "target");
        final ScopeTouch touch;
        try {
            touch = this.resolver.touched(target);
        } catch (final RuntimeException | LinkageError error) {
            throw new AssertionError("The scope resolver of " + this.definition.type().id() + " failed for "
                    + target + " with " + error + "; the server refuses such a change", error);
        }
        if (touch == null) {
            throw new AssertionError("The scope resolver of " + this.definition.type().id() + " returned null for "
                    + target + "; return ScopeTouch.none() for a change that touches no scope");
        }
        if (this.declared != null) {
            final Set<String> undeclared = new TreeSet<>(touch.scopes());
            undeclared.removeAll(this.declared);
            if (!undeclared.isEmpty()) {
                throw new AssertionError("The scope resolver of " + this.definition.type().id() + " reports the scopes "
                        + undeclared + " for " + target + ", which the module does not declare; it declares "
                        + new TreeSet<>(this.declared) + ". Declare them with module.scope(...)");
            }
        }
        return touch;
    }

    /**
     * Lists the values the server's write guard checks when a document stored whole changes from one content to
     * another: the leaves in which the two differ, as the content history records them, each of which the guard asks
     * this resolver about.
     * {@snippet lang=java id=changedLeaves :
     * final List<DocumentPath> changed = ModuleTester.of(GlossaryModule.class).scopes(GlossaryModule.GLOSSARY)
     *         .changedLeaves(before, after);
     * }
     *
     * @param before the content before the write
     * @param after  the content after it
     * @return the paths of the differing leaves, in the history's order; empty if the two encode alike
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError       if the type is stored in parts, whose changes are judged by part, or a content
     *                              cannot be encoded; use {@link ToolRun#narrowedTo} for those
     */
    @NotNull
    @Unmodifiable
    public List<DocumentPath> changedLeaves(@NotNull final T before, @NotNull final T after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        if (this.definition.storedInParts()) {
            throw new AssertionError("Documents of " + this.definition.type().id() + " are stored in parts; the "
                    + "write guard judges their parts, so test a narrowed caller with ToolRun.narrowedTo(...)");
        }
        return GuardTargets.leaves(DocumentPath.ROOT, this.encode(before), this.encode(after));
    }

    /**
     * Encodes a content as the server stores it.
     *
     * @param document the content
     * @return its JSON
     * @throws AssertionError if it cannot be encoded
     */
    @NotNull
    private JsonNode encode(@NotNull final T document) {
        return this.definition.codec().encodeStart(JsonNodeOps.INSTANCE, document)
                .getOrThrow(message -> new AssertionError("The fixture cannot be encoded: " + message));
    }

    /**
     * Checks that every value of a document resolves to at least one scope value.
     *
     * @param document a fixture document of the type
     * @throws NullPointerException if {@code document} is {@code null}
     * @throws AssertionError       if a value resolves to none; the message lists every such path
     */
    public void assertEveryLeafResolved(@NotNull final T document) {
        this.assertEveryLeafResolved(document, path -> false);
    }

    /**
     * Checks that every value of a document, except those a module leaves unscoped on purpose, resolves to at least
     * one scope value.
     *
     * <p>The values are the leaves of the document's JSON in the form the history records: objects are entered by
     * property, arrays whose elements are all objects with a string {@code id} by element, and every other array or
     * scalar is one value.
     *
     * @param document a fixture document of the type
     * @param exempt   the paths the module leaves unscoped on purpose, such as ids and source texts
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError       if the document cannot be encoded, or a value outside {@code exempt} resolves to
     *                              none; the message lists every such path
     */
    public void assertEveryLeafResolved(@NotNull final T document, @NotNull final Predicate<DocumentPath> exempt) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(exempt, "exempt");
        final JsonNode content = this.definition.codec().encodeStart(JsonNodeOps.INSTANCE, document)
                .getOrThrow(message -> new AssertionError("The fixture cannot be encoded: " + message));
        final List<DocumentPath> leaves = new ArrayList<>();
        leaves(content, DocumentPath.ROOT, leaves);
        final List<String> unresolved = new ArrayList<>();
        for (final DocumentPath leaf : leaves) {
            if (!exempt.test(leaf) && this.resolve(new ScopeTarget.Leaf(leaf)).isEmpty()) {
                unresolved.add(leaf.toString());
            }
        }
        if (!unresolved.isEmpty()) {
            throw new AssertionError("The scope resolver of " + this.definition.type().id() + " resolves "
                    + unresolved.size() + " values to no scope value, so a narrowed person could change them: "
                    + unresolved);
        }
    }

    /**
     * Collects the leaf paths below a node.
     *
     * @param node   the node
     * @param path   the node's path
     * @param leaves receives the paths
     */
    private static void leaves(@NotNull final JsonNode node,
                               @NotNull final DocumentPath path,
                               @NotNull final List<DocumentPath> leaves) {
        if (node.isObject() && !node.isEmpty()) {
            for (final Map.Entry<String, JsonNode> property : node.properties()) {
                leaves(property.getValue(), path.property(property.getKey()), leaves);
            }
        } else if (node.isArray() && !node.isEmpty() && keyed(node)) {
            for (final JsonNode element : node) {
                leaves(element, path.element(element.get("id").asString()), leaves);
            }
        } else if (!path.isRoot()) {
            leaves.add(path);
        }
    }

    /**
     * Tells whether every element of an array is an object with a unique string {@code id}.
     *
     * @param array the array
     * @return {@code true} if the history enters the array by element
     */
    private static boolean keyed(@NotNull final JsonNode array) {
        final Set<String> ids = new HashSet<>();
        for (final JsonNode element : array) {
            final JsonNode id = element.get("id");
            if (!element.isObject() || id == null || !id.isString() || !ids.add(id.asString())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the document type.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "ScopeRun[" + this.definition.type().id() + "]";
    }
}
