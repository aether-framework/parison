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

package de.splatgames.parison.server.content.document.guard.lingo;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.scope.ScopeTouch;
import de.splatgames.parison.module.api.scope.ScopeValue;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A translation module in small: tables of entries with a text per language, and sheets stored in parts whose line
 * parts sit on a layer named after their language. Its one scope is the language.
 *
 * <p>The scope resolver answers as a translation module would: a text below {@code /entries/{id}/texts/<language>}
 * touches that language, anything else of an entry (its id, the entry as a whole) touches the language as a whole,
 * the title touches nothing; a part of the kind {@code lines} touches its layer's language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LingoModule implements ParisonModule {

    /**
     * The module's id.
     */
    public static final ModuleId ID = ModuleId.of("acme.lingo");

    /**
     * The table type, stored whole.
     */
    public static final DocumentType<Table> TABLES = DocumentType.of(ID, "table", Table.class);

    /**
     * The sheet type, stored in parts.
     */
    public static final DocumentType<Sheet> SHEETS = DocumentType.of(ID, "sheet", Sheet.class);

    /**
     * The kind of the sheets' line parts; the key is {@code lines/<language>/<number>}.
     */
    public static final PartKind<Lines> LINES = PartKind.of("lines", Lines.class);

    /**
     * The language scope.
     */
    public static final ScopeRef LANGUAGE = ScopeRef.of(ID, "language");

    /**
     * Creates the module; the server instantiates it.
     */
    public LingoModule() {
        // Nothing to initialize.
    }

    /**
     * Declares the module.
     *
     * @param module the specification to fill
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Lingo");
        module.document(TABLES).data(new DataVersion(1), new Data()).initial(() -> new Table("", List.of()))
                .scopes(LingoModule::resolve);
        module.document(SHEETS).data(new DataVersion(1), new Data()).initial(() -> new Sheet(""))
                .parts(DocumentParts.<Sheet, Sheet>of(Sheet.class, sheet -> PartedContent.builder(sheet).build(),
                        PartedContent::head).withKind(LINES))
                .scopes(LingoModule::resolve);
        module.scope(LANGUAGE).title("Language").values(context -> context.languages().languages().stream()
                .map(language -> new ScopeValue(language, language)).toList());
    }

    /**
     * Tells which languages a change touches.
     *
     * @param target the place of the change
     * @return the touch
     */
    @NotNull
    static ScopeTouch resolve(@NotNull final ScopeTarget target) {
        return switch (target) {
            case ScopeTarget.Leaf leaf -> leaf(leaf.path());
            case ScopeTarget.ObjectFields fields -> "lines".equals(fields.part())
                    ? ScopeTouch.of(LANGUAGE, fields.layer()) : ScopeTouch.none();
            case ScopeTarget.Cells cells -> ScopeTouch.none();
        };
    }

    /**
     * Tells which languages a changed value touches.
     *
     * @param path the value's place
     * @return the touch
     */
    @NotNull
    private static ScopeTouch leaf(@NotNull final DocumentPath path) {
        final List<DocumentPath.Segment> segments = path.segments();
        if (segments.isEmpty() || !"entries".equals(segments.getFirst().name())) {
            return ScopeTouch.none();
        }
        if (segments.size() >= 4 && "texts".equals(segments.get(2).name())) {
            return ScopeTouch.of(LANGUAGE, segments.get(3).name());
        }
        return ScopeTouch.all(LANGUAGE);
    }

    /**
     * A translation table.
     *
     * @param title   the table's title, in no language
     * @param entries the entries
     * @param picture a file the table shows, or empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Table(@NotNull String title, @NotNull List<Entry> entries, @NotNull Optional<AssetRef> picture) {

        /**
         * Creates a table that shows no file.
         *
         * @param title   the table's title
         * @param entries the entries
         */
        public Table(@NotNull final String title, @NotNull final List<Entry> entries) {
            this(title, entries, Optional.empty());
        }
    }

    /**
     * One entry of a table.
     *
     * @param id    the entry's id
     * @param texts the text per language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String id, @NotNull Map<String, String> texts) {
    }

    /**
     * The head of a sheet.
     *
     * @param title the sheet's title, in no language
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sheet(@NotNull String title) {
    }

    /**
     * One part of a sheet's lines.
     *
     * @param texts the lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Lines(@NotNull List<String> texts) {
    }

    /**
     * The module's one data version.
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
