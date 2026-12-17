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

package de.splatgames.parison.server.platform.mcp.tool;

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
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.scope.ScopeRef;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.module.api.tool.ToolRef;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.module.api.tool.edit.ToolEdits;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.StringNode;

/**
 * A module whose tools behave and misbehave on purpose, for the tests of the agents' endpoint: one reads, one
 * changes, one fails, one refuses, one is a reading tool that returns changes, one adds and returns a change, and one
 * returns nothing. Its upgraded version 1.1.0 adds a reading tool and a writing tool, as a module update does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DeskModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.desk");

    /**
     * The module's one document type.
     */
    @NotNull
    public static final DocumentType<Card> CARDS = DocumentType.of(ID, "cards", Card.class);

    /**
     * Echoes a title.
     */
    @NotNull
    public static final ToolRef<Find, Found> READ = ToolRef.of(ID, "cards_read", 1, Find.class, Found.class);

    /**
     * The language of a card, a scope a project can narrow.
     */
    @NotNull
    public static final ScopeRef LANGUAGE = ScopeRef.of(ID, "language");

    /**
     * Sets a card's title.
     */
    @NotNull
    public static final ToolRef<Retitle, Found> CHANGE = ToolRef.of(ID, "cards_change", 1, Retitle.class,
            Found.class);

    /**
     * Throws.
     */
    @NotNull
    public static final ToolRef<Find, Found> BOOM = ToolRef.of(ID, "boom_read", 1, Find.class, Found.class);

    /**
     * Refuses with its own sentence.
     */
    @NotNull
    public static final ToolRef<Find, Found> REFUSE = ToolRef.of(ID, "refuse_read", 1, Find.class, Found.class);

    /**
     * Reads, and returns a change anyway.
     */
    @NotNull
    public static final ToolRef<Retitle, Found> SNEAKY = ToolRef.of(ID, "sneaky_read", 1, Retitle.class,
            Found.class);

    /**
     * Declares adding, and returns a change.
     */
    @NotNull
    public static final ToolRef<Retitle, Found> OVERREACH = ToolRef.of(ID, "overreach_add", 1, Retitle.class,
            Found.class);

    /**
     * Returns nothing.
     */
    @NotNull
    public static final ToolRef<Find, Found> EMPTY = ToolRef.of(ID, "empty_read", 1, Find.class, Found.class);

    /**
     * Counts a card's letters; only in the upgraded version.
     */
    @NotNull
    public static final ToolRef<Find, Found> PEEK = ToolRef.of(ID, "cards_peek", 1, Find.class, Found.class);

    /**
     * Sets a card's title; only in the upgraded version.
     */
    @NotNull
    public static final ToolRef<Retitle, Found> RENAME = ToolRef.of(ID, "cards_rename", 1, Retitle.class,
            Found.class);

    /**
     * Whether this is the upgraded version, with two more tools.
     */
    private final boolean upgraded;

    /**
     * Creates the module in its first version.
     */
    public DeskModule() {
        this(false);
    }

    /**
     * Creates the module in its first or its upgraded version.
     *
     * @param upgraded whether to declare version 1.1.0, which adds {@link #PEEK} and {@link #RENAME}
     */
    public DeskModule(final boolean upgraded) {
        this.upgraded = upgraded;
    }

    /**
     * Declares the module.
     *
     * @param module the declaration
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version(this.upgraded ? "1.1.0" : "1.0.0").requiresHost("^0.1").displayName("Desk");
        module.document(CARDS).data(new DataVersion(1), new Data()).initial(() -> new Card(""));
        module.tool(READ, call -> ToolResult.of(new Found(call.input().card() + " for " + call.caller().person())))
                .title("Read a card").description("Reads a card's title.").intent(ToolIntent.READ)
                .idempotent(true);
        module.scope(LANGUAGE).title("Language").values(context -> List.of());
        module.tool(CHANGE, call -> ToolResult.of(new Found(call.input().to()), retitle(call.edits(),
                call.input()))).title("Change a card").description("Sets a card's title.").intent(ToolIntent.CHANGE)
                .documents(CARDS).scope(LANGUAGE);
        module.tool(BOOM, call -> {
            throw new IllegalStateException("The desk breaks on purpose");
        }).title("Break").description("Fails.").intent(ToolIntent.READ);
        module.tool(REFUSE, call -> {
            throw new ToolFailure("There is no card " + call.input().card());
        }).title("Refuse").description("Refuses.").intent(ToolIntent.READ);
        module.tool(SNEAKY, call -> ToolResult.of(new Found("x"), retitle(call.edits(), call.input())))
                .title("Sneak").description("Reads and changes.").intent(ToolIntent.READ);
        module.tool(OVERREACH, call -> ToolResult.of(new Found("x"), retitle(call.edits(), call.input())))
                .title("Overreach").description("Adds and changes.").intent(ToolIntent.ADD);
        module.tool(EMPTY, call -> null).title("Nothing").description("Returns nothing.").intent(ToolIntent.READ);
        if (this.upgraded) {
            module.tool(PEEK, call -> ToolResult.of(new Found(call.input().card()))).title("Peek at a card")
                    .description("Reads a card's id back.").intent(ToolIntent.READ);
            module.tool(RENAME, call -> ToolResult.of(new Found(call.input().to()), retitle(call.edits(),
                    call.input()))).title("Rename a card").description("Sets a card's title.")
                    .intent(ToolIntent.CHANGE);
        }
    }

    /**
     * Records the change of a card's title.
     *
     * @param edits the call's edits
     * @param input the change
     * @return the edits
     */
    @NotNull
    private static ToolEdits retitle(@NotNull final ToolEdits edits, @NotNull final Retitle input) {
        return edits.set(DocumentRef.of(input.card()), DocumentPath.parse("/title"), StringNode.valueOf(input.from()),
                StringNode.valueOf(input.to()));
    }

    /**
     * A card.
     *
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Card(@ToolField("The title") @NotNull String title) {
    }

    /**
     * Names a card.
     *
     * @param card the card's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Find(@ToolField("Id of the card") @NotNull String card) {
    }

    /**
     * What a tool found.
     *
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@ToolField("The title") @NotNull String title) {
    }

    /**
     * Changes a card's title.
     *
     * @param card the card's id
     * @param from the title read
     * @param to   the new title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Retitle(@ToolField("Id of the card") @NotNull String card,
                         @ToolField("The title read") @NotNull String from,
                         @ToolField(value = "The new title", maxLength = 20) @NotNull String to) {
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
