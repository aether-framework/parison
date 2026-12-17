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

package de.splatgames.parison.server.content.reference.signs;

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
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Posts and walls whose arms name posts as plain texts, so only the module's finder knows that they are references.
 *
 * <p>The finder fails while the system property {@value #BROKEN} is {@code true}, as a module with a defect would. An
 * arm that starts with {@code ?} is one the finder does not report, as it stands for an id inside a longer text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SignModule implements ParisonModule {

    /**
     * The system property that makes the finder fail.
     */
    public static final String BROKEN = "parison.fixture.signs.broken";

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.signs");

    /**
     * A post, stored whole.
     */
    @NotNull
    public static final DocumentType<Post> POSTS = DocumentType.of(ID, "post", Post.class);

    /**
     * A wall of signs, stored in parts.
     */
    @NotNull
    public static final DocumentType<Wall> WALLS = DocumentType.of(ID, "wall", Wall.class);

    /**
     * The kind of a wall's parts.
     */
    @NotNull
    public static final PartKind<Row> ROWS = PartKind.of("rows", Row.class);

    /**
     * The kind of a reference to a post.
     */
    @NotNull
    public static final ReferenceKind POST = ReferenceKind.of(ID, "post", LocalizedText.of("Post"))
            .targets(POSTS);

    /**
     * Creates the module.
     */
    public SignModule() {
        // Nothing to initialize.
    }

    /**
     * Declares the module.
     *
     * @param module the spec to fill
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Signs");
        module.referenceKind(POST);
        module.document(POSTS).data(new DataVersion(1), new Data()).initial(() -> new Post("", List.of()))
                .findsReferences(SignModule::find);
        module.document(WALLS).data(new DataVersion(1), new Data()).initial(() -> new Wall("", Map.of()))
                .parts(DocumentParts.of(Head.class, SignModule::split, SignModule::assemble).withKind(ROWS))
                .findsReferences(SignModule::find);
    }

    /**
     * Finds the posts the arms of one piece name.
     *
     * @param part       the part, or empty for a head or a post
     * @param content    the piece
     * @param extensions the contributions, which the module does not use
     * @return the references
     * @throws IllegalStateException while {@link #BROKEN} is set
     */
    @NotNull
    private static List<FoundReference> find(@NotNull final Optional<PartKey> part,
                                             @NotNull final JsonNode content,
                                             @NotNull final Extensions extensions) {
        if (Boolean.getBoolean(BROKEN)) {
            throw new IllegalStateException("The finder of signs is broken on purpose");
        }
        final List<FoundReference> found = new ArrayList<>();
        final JsonNode arms = content.path("arms");
        for (int index = 0; index < arms.size(); index++) {
            final String arm = arms.get(index).asString("");
            if (!arm.isBlank() && !arm.startsWith("?")) {
                found.add(new FoundReference(POST.id(), arm, null, "/arms/" + index));
            }
        }
        return found;
    }

    /**
     * Splits a wall into its head and rows.
     *
     * @param wall the wall
     * @return its pieces
     */
    @NotNull
    private static PartedContent<Head> split(@NotNull final Wall wall) {
        final PartedContent.Builder<Head> content = PartedContent.builder(new Head(wall.title()));
        wall.rows().forEach((at, row) -> content.part(ROWS, ROWS.key(at), row));
        return content.build();
    }

    /**
     * Puts a wall together.
     *
     * @param content its pieces
     * @return the wall
     */
    @NotNull
    private static Wall assemble(@NotNull final PartedContent<Head> content) {
        final Map<String, Row> rows = new TreeMap<>();
        content.parts(ROWS).forEach((key, row) -> rows.put(key.value().substring("rows/".length()), row));
        return new Wall(content.head().title(), rows);
    }

    /**
     * A post.
     *
     * @param title the title
     * @param arms  the ids of the posts its arms point at
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Post(@NotNull String title, @NotNull List<String> arms) {
    }

    /**
     * A wall of signs.
     *
     * @param title the title
     * @param rows  its rows by name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Wall(@NotNull String title, @NotNull Map<String, Row> rows) {
    }

    /**
     * A wall's head.
     *
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Head(@NotNull String title) {
    }

    /**
     * A row of a wall.
     *
     * @param arms the ids of the posts its arms point at
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull List<String> arms) {
    }

    /**
     * The data versions of the module's documents: one, without fixes.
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
