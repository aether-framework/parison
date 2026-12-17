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

package de.splatgames.parison.server.content.document.rules.keyed;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * A module whose document types declare the rules: cards with unique export keys, one almanac per project, and decks
 * stored in parts with unique keys in their head.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KeyedModule implements ParisonModule {

    /**
     * The module's id.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("acme.keyed");

    /**
     * A card: its export key and the keys it had before are unique in a project, across cards and tokens.
     */
    @NotNull
    public static final DocumentType<Card> CARDS = DocumentType.of(ID, "card", Card.class);

    /**
     * A token: a card of another type that shares the cards' export key, so no token holds a card's key and no card
     * a token's.
     */
    @NotNull
    public static final DocumentType<Card> TOKENS = DocumentType.of(ID, "token", Card.class);

    /**
     * The almanac, of which a project holds one.
     */
    @NotNull
    public static final DocumentType<Almanac> ALMANACS = DocumentType.of(ID, "almanac", Almanac.class);

    /**
     * A deck stored in parts: the key in its head is unique in a project.
     */
    @NotNull
    public static final DocumentType<Deck> DECKS = DocumentType.of(ID, "deck", Deck.class);

    /**
     * The kind of a deck's parts.
     */
    @NotNull
    public static final PartKind<Leaves> LEAVES = PartKind.of("leaves", Leaves.class);

    /**
     * Creates the module.
     */
    public KeyedModule() {
        // Nothing to initialize.
    }

    /**
     * Declares the module.
     *
     * @param module the spec to fill
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID).version("1.0.0").requiresHost("^0.1").displayName("Keyed");
        module.document(CARDS).data(new DataVersion(1), new Data()).initial(() -> new Card("", List.of(), ""))
                .uniqueKeys("export_key", KeyedModule::keysOf, Set.of(TOKENS));
        module.document(TOKENS).data(new DataVersion(1), new Data()).initial(() -> new Card("", List.of(), ""))
                .uniqueKeys("export_key", KeyedModule::keysOf, Set.of(CARDS));
        module.document(ALMANACS).displayName("Almanac").displayName("de", "Almanach")
                .displayName("ja", "暦").data(new DataVersion(1), new Data()).initial(() -> new Almanac(""))
                .onePerProject();
        module.document(DECKS).data(new DataVersion(1), new Data()).initial(() -> new Deck(""))
                .parts(DocumentParts.<Deck, Deck>of(Deck.class, deck -> PartedContent.builder(deck).build(),
                        PartedContent::head).withKind(LEAVES))
                .uniqueKeys("deck_key", deck -> List.of(deck.key()))
                .namedAfterModules();
    }

    /**
     * Returns the keys a card holds: its current key and every key it had before.
     *
     * @param card the card
     * @return the keys; an empty key stands for none
     */
    @NotNull
    public static List<String> keysOf(@NotNull final Card card) {
        final List<String> keys = new ArrayList<>(card.former());
        keys.add(card.key());
        return keys;
    }

    /**
     * A card.
     *
     * @param key    the export key, empty for none yet
     * @param former the keys the card had before, which stay its own
     * @param text   the card's text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Card(@NotNull String key, @NotNull List<String> former, @NotNull String text) {
    }

    /**
     * The almanac.
     *
     * @param title the title
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Almanac(@NotNull String title) {
    }

    /**
     * A deck's head.
     *
     * @param key the deck's key, empty for none yet
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Deck(@NotNull String key) {
    }

    /**
     * A part of a deck.
     *
     * @param texts the texts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Leaves(@NotNull List<String> texts) {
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
