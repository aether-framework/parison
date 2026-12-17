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

package de.splatgames.parison.examples.extension;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnMap;
import de.splatgames.parison.examples.maps.api.MapsApi;
import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.examples.maps.api.SpawnKind;
import de.splatgames.parison.examples.maps.api.Spawns;
import de.splatgames.parison.examples.npc.NpcModule;
import de.splatgames.parison.examples.npc.Spot;
import de.splatgames.parison.examples.npc.SpotData;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Examples of how a host reads contributions, how an integration contributes to the major its target offers and adds
 * a format to the target's document type, and how a contributor tests its integration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExtensionExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private ExtensionExamples() {
    }

    /**
     * Declares the spawn kinds as a point the browser may read, each kind described by its label.
     *
     * @param module the specification to declare into
     */
    public static void declareDescribedPoint(@NotNull final ModuleSpec module) {
        // @start region="describedExtensionPoint"
        module.extensionPoint(MapsApi.SPAWN_KINDS, kind -> JsonNodeFactory.instance.objectNode()
                .put("label", kind.label()));
        // @end
    }

    /**
     * Lists the labels of the spawn kinds contributed in a project.
     *
     * @param context the context of an export
     * @return the labels, in the order of the contributions
     */
    @NotNull
    public static List<String> spawnKindLabels(@NotNull final FormatContext context) {
        // @start region="useExtensions"
        final List<String> kinds = new ArrayList<>();
        for (final Contributed<SpawnKind> kind : context.extensions().of(MapsApi.SPAWN_KINDS)) {
            kind.call(SpawnKind::label).ifPresent(kinds::add);
        }
        // @end
        return kinds;
    }

    /**
     * Contributes a spawn kind only when the target offers the point.
     *
     * @param spec the specification of an integration with the map editor
     */
    public static void contributeIfOffered(@NotNull final IntegrationSpec spec) {
        // @start region="contributeByMajor"
        if (spec.target().offers(MapsApi.SPAWN_KINDS)) {
            spec.contribute(MapsApi.SPAWN_KINDS, new NpcSpawnKind());
        }
        // @end
    }

    /**
     * Contributes a second export format to the map editor's maps: the roster of the characters placed on a map.
     *
     * @param spec the specification of an integration with the map editor
     */
    public static void contributeRosterFormat(@NotNull final IntegrationSpec spec) {
        // @start region="contributeFormat"
        spec.contributeFormat(MapsModule.MAP, new DataVersion(1), new NpcRosterFormat());
        // @end
    }

    /**
     * Counts the NPC spawn points of the project through the map editor's service, with nothing when the editor is not
     * there or too old.
     *
     * @param context the context of an export
     * @return the number of NPC spawn points the exporting person may see
     */
    public static int countNpcSpawns(@NotNull final FormatContext context) {
        // @start region="findService"
        final Optional<Spawns> spawns = context.services().find(MapsApi.SPAWNS, "^1.0");
        final int count = spawns.map(service -> service.ofKind("NPC").size()).orElse(0);
        // @end
        return count;
    }

    /**
     * Makes the characters module's payload for a spawn point and reads it back.
     *
     * @return the spot read from the payload, empty if the payload is in another version
     */
    @NotNull
    public static Optional<Spot> readSpot() {
        // @start region="readPayload"
        final ContributedPayload payload = ContributedPayload.of(NpcModule.SPOT, SpotData.CURRENT, Spot.CODEC,
                new Spot("Bram", "down"));
        final Optional<Spot> spot = payload.read(SpotData.CURRENT, Spot.CODEC);
        final Optional<Spot> inList = ContributedPayload.find(List.of(payload), NpcModule.SPOT, SpotData.CURRENT,
                Spot.CODEC);
        // @end
        return spot.equals(inList) ? spot : Optional.empty();
    }

    /**
     * Runs the characters module's integration against the map editor and defines the module without it.
     *
     * @return the definition made without the map editor's API
     * @throws IllegalStateException if the integration failed
     * @throws AssertionError if the module touches the map editor's API while defined without it
     */
    @NotNull
    public static ModuleDefinition testIntegration() {
        // @start region="testIntegration"
        final ModuleTester tester = ModuleTester.of(NpcModule.class);
        final ModulePresence maps = new ModulePresence(ModuleId.of("acme.maps"), SemanticVersion.parse("1.2.0"),
                "Maps", List.of(MapsApi.SPAWN_KINDS));

        final IntegrationOutcome outcome = tester.integrate(maps);
        final ModuleDefinition alone = tester.withoutModule(ModuleId.of("acme.maps"));
        // @end
        if (outcome.failed() || outcome.contributions().isEmpty()) {
            throw new IllegalStateException("The integration contributed nothing: " + outcome);
        }
        return alone;
    }

    /**
     * Asks the map editor's spawn list why it cannot write a spawn point whose id has a space.
     *
     * @return the refusal, which names why
     */
    @NotNull
    public static Optional<FormatRefusal> testFormatRefusal() {
        final ModuleTester tester = ModuleTester.of(MapsModule.class);
        // @start region="testFormatRefusal"
        final SpawnMap spaced = new SpawnMap(List.of(new Spawn("north gate", "guard")));

        final Optional<FormatRefusal> refusal = tester.refusal(MapsModule.MAP, "spawn-list", spaced);
        // @end
        return refusal;
    }

    /**
     * A spawn kind for the examples that labels without describing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NpcSpawnKind implements SpawnKind {

        /**
         * Creates the kind.
         */
        NpcSpawnKind() {
        }

        /**
         * Returns the label.
         *
         * @return {@code NPC}
         */
        @NotNull
        @Override
        public String label() {
            return "NPC";
        }

        /**
         * Describes nothing.
         *
         * @param spawn the spawn point
         * @return {@code null}
         */
        @Nullable
        @Override
        public String describe(@NotNull final Spawn spawn) {
            return null;
        }
    }

    /**
     * A format the characters module contributes to the map editor's maps: one line per character placed on the map.
     *
     * <p>It reads the maps in data version 1 of the map editor, the version it was written for.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NpcRosterFormat implements DocumentFormat<SpawnMap> {

        /**
         * Creates the format.
         */
        public NpcRosterFormat() {
        }

        /**
         * Returns the name export settings choose the format by.
         *
         * @return {@code npc-roster}
         */
        @NotNull
        @Override
        public String name() {
            return "npc-roster";
        }

        /**
         * Returns the name people see.
         *
         * @return {@code NPC roster}
         */
        @NotNull
        @Override
        public String displayName() {
            return "NPC roster";
        }

        /**
         * Declares the one file the format writes.
         *
         * @return the shape of {@code npcs.txt}
         */
        @NotNull
        @Override
        public ExportShape shape() {
            return ExportShape.file("npcs.txt");
        }

        /**
         * Writes the names of the map's characters, one per line, in the map's order.
         *
         * @param content the map
         * @return {@code npcs.txt}
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final SpawnMap content) {
            final StringBuilder roster = new StringBuilder();
            for (final Spawn spawn : content.spawns()) {
                if (spawn.kind().equals("NPC")) {
                    roster.append(spawn.id()).append('\n');
                }
            }
            return FileSet.builder().text("npcs.txt", roster.toString()).build();
        }
    }
}
