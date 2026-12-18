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
package de.splatgames.parison.glazz2d.contract;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.glazz2d.world.JsonText;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.schema.PropertySchema;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Patience;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starely's game kinds as project types, and the tool that makes them.
 *
 * <p>The contract data file of the module ({@code contract.json}) and Starely's project types
 * ({@code starely.tiled-project} beside this test) are generated once from Starely's contract definition,
 * {@code tools/contract28.py}: the script {@code dump-contract.py} beside this test prints the contract as JSON, and
 * {@link #tiledProject(MapContract)} makes a Tiled class of every object kind the contract defines, its required and
 * optional properties as members. Run this test with {@code -Dglazz2d.regenerate=true} to write both files again
 * after the contract changed; without it, the test fails when they no longer match what the contract makes, and is
 * skipped when Starely's checkout or Python is absent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StarelyTypesTest {

    /**
     * The generated project types, beside this test.
     */
    @NotNull
    static final String TYPES = "starely.tiled-project";

    @Test
    @Tag("corpus")
    @DisplayName("the contract data and the project types are what Starely's contract makes today")
    void generatedFilesAreCurrent() throws IOException, InterruptedException {
        final Path tools = Starely.MAP.getParent().resolve("tools");
        Assumptions.assumeTrue(Files.isRegularFile(tools.resolve("contract28.py")), "Starely's contract is not at "
                + tools + ", so the generated files are not compared");
        final Path script = resource("dump-contract.py");
        final Path output = Files.createTempFile("contract", ".json");
        final Process process;
        try {
            process = new ProcessBuilder("python3", "-I", script.toString(), tools.toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(output.toFile()).start();
        } catch (final IOException exception) {
            Files.deleteIfExists(output);
            Assumptions.abort("Python 3 is not on the path, so the generated files are not compared");
            return;
        }
        final String contract;
        try {
            process.getOutputStream().close();
            final boolean ended = process.waitFor(Patience.seconds(60), TimeUnit.SECONDS);
            if (!ended) {
                process.destroyForcibly();
            }
            assertThat(ended).as("the script ends within a minute").isTrue();
            assertThat(process.exitValue()).isZero();
            contract = Files.readString(output, StandardCharsets.UTF_8);
        } finally {
            Files.deleteIfExists(output);
        }
        final MapContract parsed = MapContract.parse(JsonMapper.builder().build()
                .readTree(contract));
        final Path contractFile = Path.of("src/main/resources/de/splatgames/parison/glazz2d/contract/contract.json");
        final Path typesFile = Path.of("src/test/resources/de/splatgames/parison/glazz2d/contract", TYPES);
        if (Boolean.getBoolean("glazz2d.regenerate")) {
            Files.writeString(contractFile, contract, StandardCharsets.UTF_8);
            Files.writeString(typesFile, tiledProject(parsed), StandardCharsets.UTF_8);
        }

        assertThat(Files.readString(contractFile, StandardCharsets.UTF_8)).isEqualTo(contract);
        assertThat(Files.readString(typesFile, StandardCharsets.UTF_8)).isEqualTo(tiledProject(parsed));
    }

    @Test
    @DisplayName("the project types have a class for each object kind of the contract, with typed members")
    void typesDescribeTheKinds() throws IOException {
        final ProjectTypes types = ModuleTester.of(MapModule.class).importFile(MapApi.TYPES, TYPES,
                Files.readAllBytes(resource(TYPES)));

        final PropertySchema lamp = PropertySchema.of(types, "lamp").orElseThrow();
        final PropertySchema home = PropertySchema.of(types, "critter_home").orElseThrow();

        assertThat(types.types()).hasSize(15);
        assertThat(lamp.fields()).extracting(field -> field.name() + ":" + field.tiledType())
                .contains("color:color", "radius:float", "sprite:object", "gradient:string", "seed:float");
        assertThat(home.fields()).extracting(field -> field.name()).contains("species", "sprite", "roam", "zone",
                "pose");
    }

    @Test
    @Tag("corpus")
    @DisplayName("every object of Starely's master fits the classes of its kind")
    void masterFitsTheTypes() throws IOException {
        final TileMap master = Starely.master();
        final ProjectTypes types = ModuleTester.of(MapModule.class).importFile(MapApi.TYPES, TYPES,
                Files.readAllBytes(resource(TYPES)));
        final List<ProjectDocument<?>> documents = List.of(new ProjectDocument<>(MapApi.MAP, "master",
                "Map - Sonnenbach", master), new ProjectDocument<>(MapApi.TYPES, "types", "starely", types));

        final List<String> problems = Starely.project(documents).services().find(MapApi.MAPS, "^1.2").orElseThrow()
                .problems("master").stream().filter(problem -> problem.source().equals("core.map"))
                .map(problem -> problem.code() + ": " + problem.message().text()).toList();

        assertThat(problems).isEmpty();
    }

    /**
     * Makes Starely's project types from the contract: a Tiled class for every object kind, used for objects, with
     * the kind's required properties and then its optional ones as members, each with its type's empty value.
     *
     * @param contract the contract
     * @return the {@code .tiled-project} file's text
     */
    @NotNull
    static String tiledProject(@NotNull final MapContract contract) {
        final Map<String, List<MapContract.Prop>> kinds = new LinkedHashMap<>();
        contract.lights().forEach((type, kind) -> kinds.put(type, kind.required()));
        contract.forage().forEach((type, kind) -> kinds.put(type, kind.required()));
        contract.ambientPoints().forEach((type, props) -> {
            final List<MapContract.Prop> all = new ArrayList<>(props);
            all.addAll(contract.ambientOptional().getOrDefault(type, List.of()));
            kinds.put(type, all);
        });
        kinds.put(contract.critterZone().type(), contract.critterZone().required());
        final List<MapContract.Prop> activity = new ArrayList<>(contract.activity().required());
        activity.addAll(contract.activityOptional());
        kinds.put(contract.activity().type(), activity);
        final StringBuilder out = new StringBuilder();
        out.append("{\n    \"automappingRulesFile\": \"\",\n    \"commands\": [\n    ],\n")
                .append("    \"compatibilityVersion\": 1100,\n    \"extensionsPath\": \"extensions\",\n")
                .append("    \"folders\": [\n        \".\"\n    ],\n    \"properties\": [\n    ],\n")
                .append("    \"propertyTypes\": [\n");
        int id = 1;
        for (final Map.Entry<String, List<MapContract.Prop>> kind : kinds.entrySet()) {
            out.append(id == 1 ? "" : ",\n").append("        {\n")
                    .append("            \"color\": \"#ffa0a0a4\",\n            \"drawFill\": true,\n")
                    .append("            \"id\": ").append(id++).append(",\n            \"members\": [\n");
            final List<MapContract.Prop> members = kind.getValue();
            for (int index = 0; index < members.size(); index++) {
                final MapContract.Prop member = members.get(index);
                final String type = member.tiledType();
                final String value = switch (type) {
                    case "int", "float", "object" -> "0";
                    case "bool" -> "false";
                    default -> "\"\"";
                };
                out.append("                {\n                    \"name\": ").append(JsonText.quote(member.name()))
                        .append(",\n                    \"type\": ").append(JsonText.quote(type))
                        .append(",\n                    \"value\": ").append(value)
                        .append("\n                }").append(index < members.size() - 1 ? ",\n" : "\n");
            }
            out.append("            ],\n            \"name\": ").append(JsonText.quote(kind.getKey())).append(",\n")
                    .append("            \"type\": \"class\",\n            \"useAs\": [\n")
                    .append("                \"object\"\n            ]\n        }");
        }
        out.append("\n    ]\n}\n");
        return out.toString();
    }

    /**
     * Finds a file beside this test.
     *
     * @param name the file's name
     * @return its path
     */
    @NotNull
    private static Path resource(@NotNull final String name) {
        return Path.of("src/test/resources/de/splatgames/parison/glazz2d/contract", name);
    }
}
