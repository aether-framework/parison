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

package de.splatgames.parison.module.api.comment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.fixture.Level;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import java.lang.invoke.MethodHandles;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests comment anchors: their payloads, and their declaration on a document type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommentAnchorTest {

    /**
     * The id of the test module.
     */
    private static final ModuleId MAPS = ModuleId.of("acme.maps");

    /**
     * The payload type of the test anchor.
     */
    private static final PayloadType AREA = PayloadType.of(MAPS, "area");

    /**
     * The test anchor.
     */
    private static final CommentAnchor<Area> ANCHOR = CommentAnchor.of(AREA, Area.CODEC);

    /**
     * The document type of the test module.
     */
    private static final DocumentType<Level> PLAN = DocumentType.of(MAPS, "plan", Level.class);

    @Test
    @DisplayName("an anchor writes its data as a payload of its type and reads it back")
    void roundTrip() {
        final ContributedPayload payload = ANCHOR.payload(new DataVersion(2), new Area(3, 4));

        assertThat(payload.type()).isEqualTo(AREA);
        assertThat(payload.version()).isEqualTo(new DataVersion(2));
        assertThat(payload.data().toString()).isEqualTo("{\"x\":3,\"y\":4}");
        assertThat(ANCHOR.read(payload).result()).contains(new Area(3, 4));
        assertThat(ANCHOR.type()).isEqualTo(AREA);
        assertThat(ANCHOR.codec()).isSameAs(Area.CODEC);
        assertThat(ANCHOR).hasToString("CommentAnchor[acme.maps:area]");
    }

    @Test
    @DisplayName("an anchor refuses a payload of another type and data its codec does not read")
    void refusesOthers() {
        final ContributedPayload other = ContributedPayload.of(PayloadType.of(MAPS, "pin"), new DataVersion(1),
                Area.CODEC, new Area(1, 1));
        final ContributedPayload broken = new ContributedPayload(AREA, new DataVersion(1),
                JsonNodeFactory.instance.objectNode().put("x", "far"));

        assertThat(ANCHOR.read(other).error()).hasValue("The anchor is of type acme.maps:pin, not acme.maps:area");
        assertThat(ANCHOR.read(broken).isError()).isTrue();
        assertThatThrownBy(() -> CommentAnchor.of(null, Area.CODEC)).isInstanceOf(NullPointerException.class)
                .hasMessage("type");
        assertThatThrownBy(() -> CommentAnchor.of(AREA, null)).isInstanceOf(NullPointerException.class)
                .hasMessage("codec");
        assertThatThrownBy(() -> ANCHOR.read(null)).isInstanceOf(NullPointerException.class).hasMessage("payload");
    }

    @Test
    @DisplayName("a document type declares its comment anchor, and a type without one has none")
    void declares() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            module.payload(AREA, new DataVersion(1), new AreaData());
            plan(module, PLAN).comments(ANCHOR);
            plan(module, DocumentType.of(MAPS, "sketch", Level.class));
        });

        assertThat(definition.document(PLAN).orElseThrow().comments()).containsSame(ANCHOR);
        assertThat(definition.documents().get(1).comments()).isEmpty();
    }

    @Test
    @DisplayName("reports an anchor the module does not declare as a payload, and one declared twice")
    void reportsProblems() {
        final List<String> problems = problems(module -> {
            identity(module);
            plan(module, PLAN).comments(ANCHOR);
            module.payload(AREA, new DataVersion(1), new AreaData());
            plan(module, DocumentType.of(MAPS, "sketch", Level.class))
                    .comments(CommentAnchor.of(PayloadType.of(MAPS, "pin"), Area.CODEC));
            plan(module, DocumentType.of(MAPS, "atlas", Level.class)).comments(ANCHOR).comments(ANCHOR);
        });

        assertThat(problems).containsExactly(
                "The comment anchor of document type acme.maps:sketch is the payload type acme.maps:pin, which the "
                        + "module does not declare; declare it with module.payload(acme.maps:pin, version, "
                        + "bootstrap)",
                "Document type acme.maps:atlas declares its comment anchor 2 times; declare it once");
    }

    @Test
    @DisplayName("comments refuses a null anchor at once and leaves the type without one")
    void rejectsNull() {
        final ModuleDefinition definition = ModuleDefinition.of(module -> {
            identity(module);
            assertThatThrownBy(() -> plan(module, PLAN).comments(null)).isInstanceOf(NullPointerException.class)
                    .hasMessage("anchor");
        });

        assertThat(definition.document(PLAN).orElseThrow().comments()).isEmpty();
    }

    /**
     * Declares the test module's identity.
     *
     * @param module the specification
     */
    private static void identity(@NotNull final ModuleSpec module) {
        module.id(MAPS).version("1.0.0").requiresHost("^0.1").displayName("Maps");
    }

    /**
     * Declares a document type with its data and initial content.
     *
     * @param module the specification
     * @param type   the type
     * @return the type's specification
     */
    @NotNull
    private static DocumentSpec<Level> plan(@NotNull final ModuleSpec module, @NotNull final DocumentType<Level> type) {
        return module.document(type).data(new DataVersion(1), new AreaData()).initial(Level::empty);
    }

    /**
     * Returns the problems of a declaration.
     *
     * @param module the declaration
     * @return the problems, in order
     */
    @NotNull
    private static List<String> problems(@NotNull final ParisonModule module) {
        try {
            ModuleDefinition.of(module);
        } catch (final ModuleDefinitionException exception) {
            return exception.problems();
        }
        throw new AssertionError("The declaration has no problems");
    }

    /**
     * The test anchor's data: a cell.
     *
     * @param x the column
     * @param y the row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Area(int x, int y) {

        /**
         * The codec.
         */
        static final Codec<Area> CODEC = RecordCodecs.derive(MethodHandles.lookup(), Area.class);
    }

    /**
     * One data version with no fixes, for the anchor and the documents alike.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AreaData implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        AreaData() {
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fixes.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // One version, nothing to migrate.
        }
    }
}
