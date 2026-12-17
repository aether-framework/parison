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

package de.splatgames.parison.server.content.document.write.shelf;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * A shelf of tags and books that name them.
 *
 * <p>A book reports the tags it names as references of {@link #TAG}. The shelf's guard refuses removing a tag and
 * tells in its sentence how many books the writer sees name it, how many name it in all as the project counts, and
 * whether the project answers a count of another module's kind, which it must not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ShelfModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.shelf");

    /**
     * The shelf, which holds the tags.
     */
    @NotNull
    public static final DocumentType<Shelf> SHELVES = DocumentType.of(ID, "shelf", Shelf.class);

    /**
     * A book, which names tags.
     */
    @NotNull
    public static final DocumentType<Book> BOOKS = DocumentType.of(ID, "book", Book.class);

    /**
     * References from a book to a tag.
     */
    @NotNull
    public static final ReferenceKind TAG = ReferenceKind.of(ID, "tag", LocalizedText.of("Tag"));

    /**
     * A kind of reference of another module, whose uses the shelf may not count.
     */
    @NotNull
    public static final ReferenceKind FOREIGN = ReferenceKind.of(ModuleId.of("acme.other"), "tag",
            LocalizedText.of("Other tag"));

    /**
     * A kind of the shelf's own id that the shelf does not declare, whose uses it may not count either.
     */
    @NotNull
    public static final ReferenceKind FORGED = ReferenceKind.of(ID, "forged", LocalizedText.of("Forged tag"));

    /**
     * Creates the module.
     */
    public ShelfModule() {
        // Nothing to initialize.
    }

    /**
     * Defines the module.
     *
     * @param module the module specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Shelf");
        module.referenceKind(TAG);
        module.document(SHELVES).data(new DataVersion(1), new Data()).initial(() -> new Shelf(List.of()))
                .guard(ShelfModule::refusal);
        module.document(BOOKS).data(new DataVersion(1), new Data()).initial(() -> new Book(List.of()))
                .findsReferences(ShelfModule::find);
    }

    /**
     * Finds the tags a book names.
     *
     * @param part       the part, always empty
     * @param content    the book as stored
     * @param extensions the contributions, unused
     * @return one reference per tag, at its path
     */
    @NotNull
    public static List<FoundReference> find(@NotNull final Optional<PartKey> part,
                                            @NotNull final JsonNode content,
                                            @NotNull final Extensions extensions) {
        final List<FoundReference> found = new ArrayList<>();
        final JsonNode tags = content.path("tags");
        for (int index = 0; index < tags.size(); index++) {
            found.add(new FoundReference(TAG.id(), tags.path(index).asString(), null, "/tags/" + index));
        }
        return found;
    }

    /**
     * Refuses removing a tag, telling the counts; {@code foreign} tells whether a count of another module's kind or
     * of an undeclared kind of the shelf's own id was answered.
     *
     * @param edit the change
     * @return {@code Tag <tag>: <seen> seen of <all>, foreign <answered>. Nothing was changed.} for the first removed
     *         tag, or {@code null} if no tag is removed
     */
    @Nullable
    public static String refusal(@NotNull final GuardedEdit<Shelf> edit) {
        final String removed = edit.before().tags().stream().filter(tag -> !edit.after().tags().contains(tag))
                .findFirst().orElse(null);
        if (removed == null) {
            return null;
        }
        final long seen = edit.documents().documents(BOOKS).stream()
                .filter(book -> book.content().tags().contains(removed)).count();
        final OptionalInt all = edit.documents().uses(TAG, removed);
        return "Tag " + removed + ": " + seen + " seen of " + (all.isPresent() ? all.getAsInt() : "?")
                + ", foreign " + (edit.documents().uses(FOREIGN, removed).isPresent()
                || edit.documents().uses(FORGED, removed).isPresent()) + ". Nothing was changed.";
    }

    /**
     * The shelf.
     *
     * @param tags its tags
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Shelf(@NotNull List<String> tags) {
    }

    /**
     * A book.
     *
     * @param tags the tags it names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Book(@NotNull List<String> tags) {
    }

    /**
     * The data versions of the module: one, with nothing to fix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Data implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Data() {
            // Nothing to initialize.
        }

        /**
         * Registers the one schema.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // One version, nothing to fix.
        }
    }
}
