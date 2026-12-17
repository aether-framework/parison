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

package de.splatgames.parison.server.content.document.notes;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import java.util.Arrays;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * The data versions of notes: version 1 stored {@code {"text": "a\\nb"}}, version 2 stores
 * {@code {"lines": ["a", "b"]}}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NotesData implements DataFixerBootstrap {

    /**
     * The current data version.
     */
    public static final DataVersion CURRENT = new DataVersion(2);

    /**
     * Creates the bootstrap.
     */
    public NotesData() {
    }

    /**
     * Registers the schemas of versions 1 and 2.
     *
     * @param schemas the registry
     */
    @Override
    public void registerSchemas(@NotNull final SchemaRegistry schemas) {
        schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        schemas.register(new Schema(CURRENT, new SimpleTypeRegistry()));
    }

    /**
     * Registers the fix from version 1 to 2.
     *
     * @param fixes the registrar
     */
    @Override
    public void registerFixes(@NotNull final FixRegistrar fixes) {
        fixes.register(NotesModule.NOTES.typeReference(), new TextToLines());
    }

    /**
     * Splits the text of version 1 into the lines of version 2.
     */
    static final class TextToLines implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        TextToLines() {
        }

        /**
         * Returns the name of the fix.
         *
         * @return {@code text-to-lines}
         */
        @NotNull
        @Override
        public String name() {
            return "text-to-lines";
        }

        /**
         * Returns the version the fix starts at.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return new DataVersion(1);
        }

        /**
         * Returns the version the fix leads to.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return CURRENT;
        }

        /**
         * Replaces the text by its lines, and fails on purpose for the text {@code explode}, so tests can see how a
         * failing fix is reported.
         *
         * @param type    the type of the input
         * @param input   the version 1 content
         * @param context the fixer context
         * @return the version 2 content
         * @throws IllegalStateException if the text is {@code explode}
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            final String text = input.get("text").asString().result().orElse("");
            if (text.equals("explode")) {
                throw new IllegalStateException("The notes fix fails on purpose");
            }
            final Stream<Dynamic<Object>> lines = text.isEmpty()
                    ? Stream.empty()
                    : Arrays.stream(text.split("\\n", -1)).map(input::createString);
            return input.remove("text").set("lines", input.createList(lines));
        }
    }
}
