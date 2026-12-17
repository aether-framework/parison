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

package de.splatgames.parison.server.content.live.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * A Tiled project through the real server and the real Map module: brought in as a folder of maps, tilesets and
 * images, stored in parts, painted live, and exported again as the files Tiled opens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class TiledProjectEndToEndTest {

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The map, as Tiled writes it.
     */
    @NotNull
    private static final String TOWN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <map version="1.10" tiledversion="1.11.1" orientation="orthogonal" renderorder="right-down" \
            width="2" height="2" tilewidth="16" tileheight="16" infinite="0" nextlayerid="3" nextobjectid="2">
             <properties>
              <property name="music" type="file" value="../images/ground.png"/>
             </properties>
             <tileset firstgid="1" source="../tilesets/ground.tsx"/>
             <layer id="1" name="Ground" width="2" height="2">
              <data encoding="csv">
            1,2,
            3,4
            </data>
             </layer>
             <objectgroup id="2" name="Spots">
              <object id="1" name="well" x="5286.7984" y="16"/>
             </objectgroup>
            </map>
            """;

    /**
     * The tileset, as Tiled writes it.
     */
    @NotNull
    private static final String GROUND = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tileset version="1.10" tiledversion="1.11.1" name="ground" tilewidth="16" tileheight="16" \
            tilecount="4" columns="2">
             <image source="../images/ground.png" width="32" height="32"/>
            </tileset>
            """;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the imported project.
     */
    private HttpTestClient owner;

    /**
     * An editor of the imported project.
     */
    private HttpTestClient editor;

    /**
     * The editor's user name.
     */
    private String editorName;

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "tpo" + suffix);
        this.editorName = "tpe" + suffix;
        this.editor = admin.createUser(this.port, this.editorName);
    }

    @Test
    @DisplayName("a Tiled folder comes in as documents in parts, takes a live stroke the tilesets allow, and exports "
            + "as Tiled's files with the stroke")
    void importsPaintsAndExports() throws Exception {
        final String project = this.importTown();
        final String projectId = project.substring(project.lastIndexOf('/') + 1);
        final String town = this.documentId(project, "town");
        final JsonNode content = this.owner.send("GET", project + "/documents/" + town, null).tree().get("content");
        final String layer = content.get("head").get("layers").get(0).get("id").stringValue();
        final List<String> keys = new ArrayList<>();
        content.get("parts").propertyNames().forEach(keys::add);
        assertThat(keys).contains("tiles/" + layer + "/0,0").anyMatch(key -> key.startsWith("objects/"));
        assertThat(content.get("head").get("tilesets").get(0).get("tileCount").intValue()).isEqualTo(4);

        try (LiveSocket socket = LiveSocket.open(this.owner, this.port)) {
            socket.subscribe(projectId, town, null, null);
            assertThat(socket.op(town, "grid.set", "{\"part\":\"tiles\",\"layer\":\"" + layer + "\",\"cells\":[1,1,"
                    + "2147483650]}").path("t").asString()).isEqualTo("ack");
            final JsonNode refused = socket.op(town, "grid.set", "{\"part\":\"tiles\",\"layer\":\"" + layer
                    + "\",\"cells\":[0,0,5]}");
            assertThat(refused.path("t").asString()).isEqualTo("nack");
            assertThat(refused.path("reason").asString()).isEqualTo("unknown-tile");
        }

        final Map<String, byte[]> archive = unzip(this.owner.download("POST", project + "/export", null).body());
        assertThat(text(archive.get("maps/town.tmx"))).isEqualTo(TOWN.replace("3,4\n", "3,2147483650\n"));
        assertThat(text(archive.get("tilesets/ground.tsx"))).isEqualTo(GROUND);
        assertThat(archive).containsKey("images/ground.png");
    }

    @Test
    @DisplayName("an editor who does not see the tilesets and images exports the paths the map was read with, and "
            + "nothing of the hidden folders")
    void hiddenTargetsRevealNothing() {
        final String project = this.importTown();
        assertThat(this.owner.send("PUT", project + "/members/" + this.editorName, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        this.restrictView(project, this.folderId(project, "tilesets"));
        this.restrictView(project, this.folderId(project, "images"));

        final Map<String, byte[]> archive = unzip(this.editor.download("POST", project + "/export", null).body());

        assertThat(text(archive.get("maps/town.tmx"))).isEqualTo(TOWN);
        assertThat(archive.keySet()).noneMatch(path -> path.startsWith("tilesets/") || path.startsWith("images/"));
    }

    /**
     * Brings the Tiled folder into a new project of the owner.
     *
     * @return the project's path
     */
    @NotNull
    private String importTown() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("maps/town.tmx", TOWN.getBytes(StandardCharsets.UTF_8));
        files.put("tilesets/ground.tsx", GROUND.getBytes(StandardCharsets.UTF_8));
        files.put("images/ground.png", png());
        final String boundary = "tpe-" + UUID.randomUUID();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"up.zip\""
                + "\r\nContent-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(zip(files));
        body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\nTown "
                + RUN.incrementAndGet() + "\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import-files",
                "multipart/form-data; boundary=" + boundary, body.toByteArray());
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.body()).doesNotContain("paths-unresolved");
        return imported.location();
    }

    /**
     * Finds a document by name.
     *
     * @param project the project's path
     * @param name    the document's name
     * @return its id
     */
    @NotNull
    private String documentId(@NotNull final String project, @NotNull final String name) {
        final List<String> found = new ArrayList<>();
        this.owner.send("GET", project + "/documents", null).tree().forEach(document -> {
            if (document.get("name").stringValue().equals(name)) {
                found.add(document.get("id").stringValue());
            }
        });
        assertThat(found).as("document " + name).hasSize(1);
        return found.getFirst();
    }

    /**
     * Finds a folder by name.
     *
     * @param project the project's path
     * @param name    the folder's name
     * @return its id
     */
    @NotNull
    private String folderId(@NotNull final String project, @NotNull final String name) {
        final JsonNode folders = this.owner.send("GET", project + "/folders", null).tree();
        final List<String> found = new ArrayList<>();
        (folders.isArray() ? folders : folders.get("folders")).forEach(folder -> {
            if (folder.get("name").stringValue().equals(name)) {
                found.add(folder.get("id").stringValue());
            }
        });
        assertThat(found).as("folder " + name).hasSize(1);
        return found.getFirst();
    }

    /**
     * Restricts who sees a folder to the project's owners and administrators.
     *
     * @param project the project's path
     * @param folder  the folder's id
     */
    private void restrictView(@NotNull final String project, @NotNull final String folder) {
        final String path = project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("view", Map.of("restricted", true, "people", List.of()));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Returns a small PNG image of 32 by 32 pixels.
     *
     * @return its bytes
     */
    @NotNull
    private static byte[] png() {
        final BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(3, 4, 0xff336699);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }

    /**
     * Packs files into a ZIP.
     *
     * @param files the files by path
     * @return the archive
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, byte[]> files) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    /**
     * Unpacks an archive.
     *
     * @param zip the archive
     * @return the files by path
     */
    @NotNull
    private static Map<String, byte[]> unzip(@NotNull final byte[] zip) {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }

    /**
     * Returns a file's text.
     *
     * @param bytes the file, or {@code null}
     * @return the text
     */
    @NotNull
    private static String text(@Nullable final byte[] bytes) {
        assertThat(bytes).as("the file").isNotNull();
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
