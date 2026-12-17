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

package de.splatgames.parison.examples.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleDefinitionException;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the examples of references in module records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReferenceExamplesTest {

    @Test
    @DisplayName("the tileset example finds its sheet and its pinned preview")
    void findsTilesetReferences() {
        final UUID sheet = UUID.fromString("0193f0c4-0000-7000-8000-000000000001");
        final UUID preview = UUID.fromString("0193f0c4-0000-7000-8000-000000000002");

        final List<FoundReference> found = ReferenceExamples.findReferences(new ReferenceExamples.Tileset("Forest",
                16, 16, AssetRef.of(sheet), Optional.of(AssetRef.pinned(preview, 2))));

        assertThat(found).containsExactly(
                new FoundReference("asset", "0193f0c4-0000-7000-8000-000000000001", null, "/image"),
                new FoundReference("asset", "0193f0c4-0000-7000-8000-000000000002", 2, "/preview"));
    }

    @Test
    @DisplayName("the location example is a reference of the module's own kind")
    void findsLocations() {
        final ReferenceExamples.LocationRef harbor = new ReferenceExamples.LocationRef("sonnenbach", "harbor");
        final JsonNode content = ReferenceExamples.LocationRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, harbor)
                .getOrThrow(IllegalStateException::new);

        final List<FoundReference> found = References.find(ReferenceExamples.LocationRef.CODEC, content)
                .getOrThrow(IllegalStateException::new);

        assertThat(ReferenceExamples.LocationRef.LOCATION.id()).isEqualTo("acme.maps/location");
        assertThat(found).containsExactly(new FoundReference("acme.maps/location", "sonnenbach#harbor", null, ""));
    }

    @Test
    @DisplayName("a module declares the kind of its own references, and a foreign or repeated kind is refused")
    void declaresKinds() {
        final ModuleDefinition maps = ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.maps")).version("1.0.0").requiresHost("^0.1").displayName("Maps");
            ReferenceExamples.declareReferenceKind(module);
        });

        assertThat(maps.referenceKinds()).containsExactly(ReferenceExamples.LocationRef.LOCATION);
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.quests")).version("1.0.0").requiresHost("^0.1").displayName("Quests");
            ReferenceExamples.declareReferenceKind(module);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("does not belong to acme.quests");
        assertThatThrownBy(() -> ModuleDefinition.of(module -> {
            module.id(ModuleId.of("acme.maps")).version("1.0.0").requiresHost("^0.1").displayName("Maps");
            ReferenceExamples.declareReferenceKind(module);
            ReferenceExamples.declareReferenceKind(module);
        })).isInstanceOf(ModuleDefinitionException.class).hasMessageContaining("declared more than once");
    }

    @Test
    @DisplayName("the finder example finds the slots another module contributed, and only those that name a target")
    void findsSlots() {
        final ReferenceKind quest = ReferenceKind.of(ModuleId.of("acme.quests"), "quest", LocalizedText.of("Quest"));
        final Extensions modules = Extensions.from(List.of(
                Contributed.of(ReferenceExamples.SLOTS, ModuleId.of("acme.quests"),
                        new ReferenceExamples.SlotKind("start", quest)),
                Contributed.of(ReferenceExamples.SLOTS, ModuleId.of("acme.quests"),
                        new ReferenceExamples.SlotKind("end", quest))));
        final JsonNode content = JsonMapper.shared().readTree(
                "{\"slots\": {\"start\": \"quest-1\", \"end\": \"\", \"note\": \"quest-2\"}}");

        assertThat(ReferenceExamples.find(Optional.empty(), content, modules)).containsExactly(
                new FoundReference("acme.quests/quest", "quest-1", null, "/slots/start"));
    }
}
