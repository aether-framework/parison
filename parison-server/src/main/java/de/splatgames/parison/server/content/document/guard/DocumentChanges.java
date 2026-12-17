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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.tool.internal.GuardTargets;
import de.splatgames.parison.server.content.history.service.ContentDiff;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Turns what a write is about to store into the changes the {@linkplain WriteGuard guard} checks.
 *
 * <p>The changes are those the content history records for the same write: the leaves in which a whole document's
 * content differs (the walk of {@link ContentDiff}, shared with the module test kit through {@link GuardTargets}),
 * the leaves of a head below {@code /head}, and each part whose content differs. So the guard judges exactly what the
 * history will say was changed, no more and no less, and a module's test of a narrowed caller judges the same.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DocumentChanges {

    /**
     * The path of a head in a document's whole form.
     */
    @NotNull
    private static final DocumentPath HEAD = DocumentPath.ROOT.property(DocumentParts.HEAD);

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private DocumentChanges() {
    }

    /**
     * Lists the leaves in which a whole document's content differs.
     *
     * @param before the stored content, or {@code null} for a new document
     * @param after  the content to store
     * @return one change per differing leaf, in the history's order
     */
    @NotNull
    @Unmodifiable
    public static List<DocumentChange> whole(@Nullable final JsonNode before, @Nullable final JsonNode after) {
        return leaves(DocumentPath.ROOT, before, after);
    }

    /**
     * Lists the leaves in which the head of a document stored in parts differs, below {@code /head}.
     *
     * @param before the stored head, or {@code null} for a new document
     * @param after  the head to store, or {@code null} if the write keeps the head
     * @return one change per differing leaf; empty when {@code after} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<DocumentChange> head(@Nullable final JsonNode before, @Nullable final JsonNode after) {
        if (after == null) {
            return List.of();
        }
        return leaves(HEAD, before, after);
    }

    /**
     * Lists the parts a write changes.
     *
     * @param <B>    the type of the stored parts
     * @param before the stored parts by key; a key that is absent has no part
     * @param after  the parts to store by key, {@code null} for a removal
     * @param same   tells whether a stored part holds a content to store
     * @return one change per part that is added, removed or changed, in the order of {@code after}
     * @throws IllegalArgumentException if a key is not a valid part key
     */
    @NotNull
    @Unmodifiable
    public static <B> List<DocumentChange> parts(@NotNull final Map<String, B> before,
                                                 @NotNull final Map<String, JsonNode> after,
                                                 @NotNull final BiPredicate<B, JsonNode> same) {
        Objects.requireNonNull(same, "same");
        final List<DocumentChange> changes = new ArrayList<>();
        for (final Map.Entry<String, JsonNode> entry : after.entrySet()) {
            final B stored = before.get(entry.getKey());
            final boolean changed = entry.getValue() == null ? stored != null
                    : stored == null || !same.test(stored, entry.getValue());
            if (changed) {
                changes.add(new DocumentChange.Part(PartKey.of(entry.getKey()), null));
            }
        }
        return List.copyOf(changes);
    }

    /**
     * Lists the differing leaves below a prefix, with the module test kit's walk, so a module's test of a narrowed
     * caller refuses exactly what this guard refuses.
     *
     * @param prefix the place of both values in the document's whole form
     * @param before the earlier value
     * @param after  the later value
     * @return the changes
     */
    @NotNull
    @Unmodifiable
    private static List<DocumentChange> leaves(@NotNull final DocumentPath prefix,
                                               @Nullable final JsonNode before,
                                               @Nullable final JsonNode after) {
        final List<DocumentChange> changes = new ArrayList<>();
        for (final DocumentPath leaf : GuardTargets.leaves(prefix, before, after)) {
            changes.add(new DocumentChange.Leaf(leaf));
        }
        return List.copyOf(changes);
    }
}
