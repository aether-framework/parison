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

package de.splatgames.parison.server.content.asset.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.blob.service.media.Sounds;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.ZipEntry;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Adds, replaces, lists, hands out, renames, moves and deletes files over real HTTP, under folder access, with their
 * revisions, content headers, ranges, previews and batches, and carries them through folder deletions and their undo.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class AssetApiTest {

    /**
     * Reads batch indexes.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * A name part unique to the test.
     */
    private String run;

    /**
     * The path of the project.
     */
    private String project;

    @BeforeEach
    void bringFilesIn() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + this.run);
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("Art/logo.png", "PNG");
        files.put("Art/Deep/sketch.svg", "<svg/>");
        files.put("readme.md", "Hello");
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import-files",
                "multipart/form-data; boundary=b" + this.run, importBody("b" + this.run, zip(files),
                        "{\"Art/logo.png\":\"keep\",\"Art/Deep/sketch.svg\":\"keep\",\"readme.md\":\"keep\"}"));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        this.project = imported.location();
    }

    @Test
    @DisplayName("lists the files with their folders and hands one out as an attachment, byte for byte")
    void listsAndDownloads() {
        final Map<String, JsonNode> files = this.files(this.owner);

        assertThat(files.keySet()).containsExactlyInAnyOrder("logo.png", "sketch.svg", "readme.md");
        assertThat(files.get("readme.md").get("folder").isNull()).isTrue();
        assertThat(files.get("logo.png").get("size").longValue()).isEqualTo(3);
        assertThat(files.get("logo.png").get("canChange").booleanValue()).isTrue();
        assertThat(files.get("logo.png").get("revision").intValue()).isEqualTo(1);
        assertThat(files.get("logo.png").get("revisions").intValue()).isEqualTo(1);
        assertThat(files.get("logo.png").get("mediaType").stringValue()).as("three bytes are no PNG")
                .isEqualTo("application/octet-stream");
        assertThat(files.get("logo.png").get("width").isNull()).isTrue();
        final HttpResponse<byte[]> sketch = this.owner.fetch("GET", this.content(files.get("sketch.svg"), 1), null,
                Map.of());
        assertThat(new String(sketch.body(), StandardCharsets.UTF_8)).isEqualTo("<svg/>");
        assertThat(header(sketch, "Content-Type")).isEqualTo("application/octet-stream");
        assertThat(header(sketch, "Content-Disposition")).startsWith("attachment").contains("sketch.svg");
        assertThat(header(sketch, "X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(sketch.headers().allValues("Content-Security-Policy")).anyMatch(policy -> policy
                .startsWith("sandbox"));
        assertThat(header(sketch, "Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
        assertThat(header(sketch, "Cache-Control")).isEqualTo("private, max-age=31536000, immutable");
        assertThat(header(sketch, "ETag")).doesNotContain(sha256("<svg/>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("a member never sees, reads or changes a file in a folder hidden from them, on any route")
    void keepsHiddenFilesHidden() {
        final HttpTestClient editor = this.member("eddi", "EDITOR");
        final String art = this.folderId("Art");
        final JsonNode logo = this.files(this.owner).get("logo.png");
        final String id = logo.get("id").stringValue();
        final String path = this.project + "/assets/" + id;
        this.restrictView(art);

        assertThat(this.files(editor).keySet()).containsExactly("readme.md");
        assertThat(editor.fetch("GET", this.content(logo, 1), null, Map.of()).statusCode()).isEqualTo(404);
        assertThat(editor.fetch("GET", path + "/revisions/1/preview", null, Map.of()).statusCode()).isEqualTo(404);
        assertThat(editor.send("GET", path + "/revisions", null).status()).isEqualTo(404);
        assertThat(editor.send("PATCH", path, HttpTestClient.json(Map.of("name", "x.png", "version", 0))).status())
                .isEqualTo(404);
        assertThat(editor.send("DELETE", path + "?version=0", null).status()).isEqualTo(404);
        assertThat(editor.send("POST", path + "/revisions/1/restore", HttpTestClient.json(Map.of("version", 0)))
                .status()).isEqualTo(404);
        assertThat(editor.upload(path + "/revisions?version=0", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "x.png", png(8, 8))))).status()).isEqualTo(404);
        final String missing = this.project + "/assets/" + UUID.randomUUID();
        assertThat(editor.send("GET", missing + "/revisions", null).body()).as("hidden reads like missing")
                .isEqualTo(editor.send("GET", path + "/revisions", null).body().replace(id, missing.substring(
                        missing.lastIndexOf('/') + 1)));
        final Batch batch = this.batch(editor, List.of(id), null);
        assertThat(batch.index().get("files")).isEmpty();
        assertThat(batch.index().get("skipped")).as("a hidden file is not even skipped").isEmpty();
        assertThat(this.files(this.owner)).containsKey("logo.png");
    }

    @Test
    @DisplayName("a viewer reads but does not change; renames and moves need the version and a free name")
    void renamesAndMoves() {
        final HttpTestClient viewer = this.member("vera", "VIEWER");
        final JsonNode readme = this.files(this.owner).get("readme.md");
        final String path = this.project + "/assets/" + readme.get("id").stringValue();
        final String art = this.folderId("Art");

        assertThat(this.files(viewer).get("readme.md").get("canChange").booleanValue()).isFalse();
        assertThat(viewer.send("PATCH", path, HttpTestClient.json(Map.of("name", "a.md", "version", 0))).status())
                .isEqualTo(403);
        assertThat(viewer.upload(this.project + "/assets", multipartType(), multipart(Map.of(), List.of(
                new Part("file", "v.png", png(4, 4))))).status()).isEqualTo(403);
        assertThat(this.owner.send("PATCH", path, HttpTestClient.json(Map.of("name", "a.md"))).status())
                .isEqualTo(422);
        assertThat(this.owner.send("PATCH", path, HttpTestClient.json(Map.of("name", "a.md", "version", 7)))
                .tree().get("type").stringValue()).isEqualTo("urn:parison:problem:version-conflict");
        assertThat(this.owner.send("PATCH", path, HttpTestClient.json(Map.of("name", "Deep", "folder", art,
                "version", 0))).tree().get("type").stringValue()).isEqualTo("urn:parison:problem:name-taken");
        final HttpTestClient.Answer moved = this.owner.send("PATCH", path, HttpTestClient.json(Map.of("name",
                "README.md", "folder", art, "version", 0)));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.tree().get("folder").stringValue()).isEqualTo(art);
        assertThat(moved.tree().get("version").longValue()).isEqualTo(1);
        final HttpTestClient.Answer clash = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "readme.md", "parent", art)));
        assertThat(clash.tree().get("type").stringValue()).as("a folder cannot take a file's name")
                .isEqualTo("urn:parison:problem:name-taken");
        assertThat(this.kinds()).contains("FILE_RENAMED", "FILE_MOVED");
        assertThat(this.owner.send("DELETE", path + "?version=1", null).status()).isEqualTo(200);
        assertThat(this.files(this.owner)).doesNotContainKey("README.md");
        assertThat(this.kinds()).contains("FILE_DELETED");
    }

    @Test
    @DisplayName("uploads an image into a folder with its size read from its bytes, and refuses a taken name")
    void uploadsOne() {
        final String art = this.folderId("Art");
        final byte[] sheet = png(48, 32);

        final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets?folder=" + art,
                multipartType(), multipart(Map.of(), List.of(new Part("file", "forest.png", sheet))));

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.location()).endsWith("/assets/" + added.tree().get("id").stringValue() + "/revisions");
        final JsonNode file = added.tree();
        assertThat(file.get("name").stringValue()).isEqualTo("forest.png");
        assertThat(file.get("folder").stringValue()).isEqualTo(art);
        assertThat(file.get("mediaType").stringValue()).isEqualTo("image/png");
        assertThat(file.get("width").intValue()).isEqualTo(48);
        assertThat(file.get("height").intValue()).isEqualTo(32);
        assertThat(file.get("frames").intValue()).isEqualTo(1);
        assertThat(file.get("size").longValue()).isEqualTo(sheet.length);
        final HttpResponse<byte[]> content = this.owner.fetch("GET", this.content(file, 1), null, Map.of());
        assertThat(content.body()).isEqualTo(sheet);
        assertThat(header(content, "Content-Type")).isEqualTo("image/png");
        assertThat(header(content, "Content-Disposition")).startsWith("inline");
        assertThat(this.kinds()).contains("FILE_ADDED");

        final HttpTestClient.Answer again = this.owner.upload(this.project + "/assets?folder=" + art,
                multipartType(), multipart(Map.of(), List.of(new Part("file", "FOREST.png", sheet))));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:name-taken");
        final HttpTestClient.Answer renamed = this.owner.upload(this.project + "/assets", multipartType(),
                multipart(Map.of("name", "copy.png"), List.of(new Part("file", "forest.png", sheet))));
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(201);
        assertThat(renamed.tree().get("name").stringValue()).isEqualTo("copy.png");
        assertThat(renamed.tree().get("folder").isNull()).isTrue();
        assertThat(this.owner.send("GET", this.project + "/storage", null).tree().get("contents").longValue())
                .as("identical bytes are stored once").isEqualTo(4);
    }

    @Test
    @DisplayName("uploads 120 files at once, all or none, and names the file that stopped them")
    void uploadsMany() {
        final List<Part> parts = new ArrayList<>();
        for (int index = 0; index < 120; index++) {
            parts.add(new Part("files", "tile" + index + ".png", png(16, 16 + index)));
        }

        final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets/many", multipartType(),
                multipart(Map.of(), parts));

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.tree().size()).isEqualTo(120);
        assertThat(added.tree().get(4).get("height").intValue()).isEqualTo(20);
        final List<Part> clashing = List.of(new Part("files", "new.png", png(4, 4)),
                new Part("files", "tile2.png", png(4, 4)));
        final HttpTestClient.Answer refused = this.owner.upload(this.project + "/assets/many", multipartType(),
                multipart(Map.of(), clashing));
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.tree().get("file").stringValue()).isEqualTo("tile2.png");
        assertThat(this.files(this.owner)).doesNotContainKey("new.png");
        final HttpTestClient.Answer twice = this.owner.upload(this.project + "/assets/many", multipartType(),
                multipart(Map.of(), List.of(new Part("files", "a.png", png(4, 4)), new Part("files", "A.png",
                        png(4, 4)))));
        assertThat(twice.status()).isEqualTo(409);
        assertThat(twice.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:name-taken");
    }

    @Test
    @DisplayName("refuses an image beyond the limits or with more than an image, with typed problems")
    void refusesImagesBeyondTheLimits() {
        final byte[] huge = png(8, 8);
        // The header claims 20,000 x 8 pixels, more than the 16,384 pixels a side may have.
        ByteBuffer.wrap(huge).putInt(16, 20_000);
        final byte[] polyglot = concat(png(8, 8), "<html>".getBytes(StandardCharsets.UTF_8));

        final HttpTestClient.Answer tooLarge = this.owner.upload(this.project + "/assets", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "huge.png", huge))));
        final HttpTestClient.Answer twoFaced = this.owner.upload(this.project + "/assets", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "two.png", polyglot))));

        assertThat(tooLarge.status()).isEqualTo(422);
        assertThat(tooLarge.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:image-too-large");
        assertThat(tooLarge.tree().get("file").stringValue()).isEqualTo("huge.png");
        assertThat(twoFaced.status()).isEqualTo(422);
        assertThat(twoFaced.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:image-polyglot");
        assertThat(this.files(this.owner)).doesNotContainKeys("huge.png", "two.png");
    }

    @Test
    @DisplayName("a sound is told by its bytes, has its length, is heard in place and can never run as a page")
    void storesSounds() {
        final byte[] waltz = Sounds.wav(8_000, 1_500);
        final JsonNode added = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "waltz.html", waltz)))).tree();

        assertThat(added.get("mediaType").stringValue()).isEqualTo("audio/wav");
        assertThat(added.get("durationMs").intValue()).isEqualTo(1_500);
        assertThat(added.get("width").isNull()).isTrue();
        final HttpResponse<byte[]> heard = this.owner.fetch("GET", this.content(added, 1), null,
                Map.of("Range", "bytes=0-"));
        assertThat(heard.statusCode()).isEqualTo(206);
        assertThat(heard.body()).isEqualTo(waltz);
        assertThat(header(heard, "Content-Type")).isEqualTo("audio/wav");
        assertThat(header(heard, "Content-Disposition")).startsWith("inline");
        assertThat(header(heard, "X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(header(heard, "Content-Security-Policy")).isEqualTo("sandbox; default-src 'none'");
        assertThat(header(heard, "Cross-Origin-Resource-Policy")).isEqualTo("same-origin");

        final String path = this.project + "/assets/" + id(added);
        final HttpTestClient.Answer replaced = this.owner.upload(path + "/revisions?version=0", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "waltz.mp3", Sounds.mp3(100)))));
        assertThat(replaced.tree().get("mediaType").stringValue()).isEqualTo("audio/mpeg");
        assertThat(replaced.tree().get("durationMs").intValue()).isEqualTo(2_612);
        final JsonNode revisions = this.owner.send("GET", path + "/revisions", null).tree();
        assertThat(revisions.get(0).get("durationMs").intValue()).isEqualTo(2_612);
        assertThat(revisions.get(1).get("durationMs").intValue()).isEqualTo(1_500);
        assertThat(revisions.get(1).get("originalName").stringValue()).isEqualTo("waltz.html");
        assertThat(this.owner.send("DELETE", path + "?version=1", null).status()).isEqualTo(200);
        assertThat(this.owner.fetch("GET", path + "/revisions/2/content", null, Map.of()).statusCode())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("refuses a sound that is too long, and hands a two-faced one out as a download only")
    void guardsSounds() {
        final HttpTestClient.Answer tooLong = this.owner.upload(this.project + "/assets", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "day.ogg", Sounds.opus(0, 48_000L * 86_400)))));
        assertThat(tooLong.status()).isEqualTo(422);
        assertThat(tooLong.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:sound-too-long");
        assertThat(tooLong.tree().get("file").stringValue()).isEqualTo("day.ogg");
        assertThat(this.files(this.owner)).doesNotContainKey("day.ogg");

        final byte[] twoFaced = Sounds.concat(Sounds.tag("<html><script>alert(1)</script>"), Sounds.mp3(9));
        final JsonNode stored = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "two.mp3", twoFaced)))).tree();
        assertThat(stored.get("durationMs").isNull()).isTrue();
        final HttpResponse<byte[]> content = this.owner.fetch("GET", this.content(stored, 1), null, Map.of());
        assertThat(header(content, "Content-Type")).isEqualTo("application/octet-stream");
        assertThat(header(content, "Content-Disposition")).startsWith("attachment");
    }

    @Test
    @DisplayName("an upload of 20 MB passes the request body limit and comes back byte for byte, also in ranges")
    void acceptsLargeUploadsAndServesRanges() {
        final byte[] sound = new byte[20_000_000];
        new Random(7).nextBytes(sound);

        final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "theme.ogg", sound))));

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        final String content = this.content(added.tree(), 1);
        final HttpResponse<byte[]> part = this.owner.fetch("GET", content, null, Map.of("Range", "bytes=100-109"));
        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.body()).isEqualTo(Arrays.copyOfRange(sound, 100, 110));
        assertThat(header(part, "Content-Range")).isEqualTo("bytes 100-109/20000000");
        final HttpResponse<byte[]> whole = this.owner.fetch("GET", content, null, Map.of());
        assertThat(whole.body()).isEqualTo(sound);
        assertThat(header(whole, "Accept-Ranges")).isEqualTo("bytes");
        assertThat(this.owner.fetch("GET", content, null, Map.of("If-None-Match", header(whole, "ETag")))
                .statusCode()).isEqualTo(304);
        assertThat(this.owner.fetch("GET", content, null, Map.of("Range", "bytes=30000000-")).statusCode())
                .isEqualTo(416);
    }

    @Test
    @DisplayName("replacing adds a revision; the old one stays readable and restoring it adds it again as the newest")
    void replacesAndRestores() {
        final byte[] first = png(32, 32);
        final byte[] second = png(32, 64);
        final JsonNode added = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "hero.png", first)))).tree();
        final String path = this.project + "/assets/" + added.get("id").stringValue();

        final HttpTestClient.Answer replaced = this.owner.upload(path + "/revisions?version=0", multipartType(),
                multipart(Map.of(), List.of(new Part("file", "hero-new.png", second))));

        assertThat(replaced.status()).as(replaced.body()).isEqualTo(201);
        assertThat(replaced.location()).endsWith(path + "/revisions/2/content");
        assertThat(replaced.tree().get("revision").intValue()).isEqualTo(2);
        assertThat(replaced.tree().get("revisions").intValue()).isEqualTo(2);
        assertThat(replaced.tree().get("name").stringValue()).as("the file keeps its name").isEqualTo("hero.png");
        assertThat(replaced.tree().get("height").intValue()).isEqualTo(64);
        assertThat(this.owner.fetch("GET", path + "/revisions/1/content", null, Map.of()).body()).isEqualTo(first);
        assertThat(this.owner.fetch("GET", path + "/revisions/2/content", null, Map.of()).body()).isEqualTo(second);
        assertThat(this.owner.fetch("GET", path + "/revisions/3/content", null, Map.of()).statusCode())
                .isEqualTo(404);
        assertThat(this.owner.upload(path + "/revisions?version=0", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "late.png", first)))).tree().get("type").stringValue())
                .isEqualTo("urn:parison:problem:version-conflict");
        final JsonNode revisions = this.owner.send("GET", path + "/revisions", null).tree();
        assertThat(revisions.get(0).get("number").intValue()).isEqualTo(2);
        assertThat(revisions.get(0).get("current").booleanValue()).isTrue();
        assertThat(revisions.get(0).get("originalName").stringValue()).isEqualTo("hero-new.png");
        assertThat(revisions.get(0).get("createdBy").get("username").stringValue()).isEqualTo("olga" + this.run);
        assertThat(revisions.get(1).get("current").booleanValue()).isFalse();

        final HttpTestClient.Answer restored = this.owner.send("POST", path + "/revisions/1/restore",
                HttpTestClient.json(Map.of("version", 1)));

        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(restored.tree().get("revision").intValue()).isEqualTo(3);
        assertThat(restored.tree().get("height").intValue()).isEqualTo(32);
        assertThat(this.owner.fetch("GET", path + "/revisions/3/content", null, Map.of()).body()).isEqualTo(first);
        final JsonNode after = this.owner.send("GET", path + "/revisions", null).tree();
        assertThat(after.get(0).get("sameAs").intValue()).as("revision 3 holds what revision 1 held").isEqualTo(1);
        assertThat(after.get(1).get("sameAs").isNull()).isTrue();
        assertThat(after.get(2).get("sameAs").isNull()).as("the first holder names none").isTrue();
        assertThat(this.owner.send("POST", path + "/revisions/9/restore", HttpTestClient.json(Map.of("version", 2)))
                .status()).isEqualTo(404);
        assertThat(this.kinds()).contains("FILE_REPLACED");
        assertThat(this.owner.send("GET", this.project + "/storage", null).tree().get("bytes").longValue())
                .as("the restore stores nothing again").isEqualTo(3 + 6 + 5 + first.length + second.length);
    }

    @Test
    @DisplayName("previews a large image small, answers a small one with its original, and none for other files")
    void previews() {
        final byte[] large = png(300, 200);
        final byte[] small = png(40, 20);
        final JsonNode big = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "panorama.png", large)))).tree();
        final JsonNode tile = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "tile.png", small)))).tree();
        final String bigPath = this.project + "/assets/" + big.get("id").stringValue() + "/revisions/1/preview";

        final HttpResponse<byte[]> preview = this.owner.fetch("GET", bigPath + "?size=64", null, Map.of());

        assertThat(preview.statusCode()).isEqualTo(200);
        assertThat(header(preview, "Content-Type")).isEqualTo("image/png");
        assertThat(header(preview, "X-Content-Type-Options")).isEqualTo("nosniff");
        final BufferedImage decoded = read(preview.body());
        assertThat(decoded.getWidth()).isEqualTo(64);
        assertThat(decoded.getHeight()).isEqualTo(43);
        assertThat(this.owner.fetch("GET", bigPath + "?size=64", null, Map.of()).body()).as("kept and reused")
                .isEqualTo(preview.body());
        assertThat(read(this.owner.fetch("GET", bigPath + "?size=256", null, Map.of()).body()).getWidth())
                .isEqualTo(256);
        assertThat(this.owner.fetch("GET", this.project + "/assets/" + tile.get("id").stringValue()
                + "/revisions/1/preview?size=64", null, Map.of()).body()).as("smaller than a preview").isEqualTo(small);
        assertThat(this.owner.fetch("GET", bigPath + "?size=100", null, Map.of()).statusCode()).isEqualTo(422);
        final JsonNode sketch = this.files(this.owner).get("sketch.svg");
        assertThat(this.owner.fetch("GET", this.project + "/assets/" + sketch.get("id").stringValue()
                + "/revisions/1/preview", null, Map.of()).statusCode()).as("SVG is never decoded").isEqualTo(404);
    }

    @Test
    @DisplayName("a batch carries many images in one answer, previews where asked, and says what it leaves out")
    void answersBatches() {
        final byte[] one = png(16, 16);
        final byte[] two = png(16, 32);
        final byte[] large = png(300, 100);
        final JsonNode first = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "one.png", one)))).tree();
        final JsonNode second = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "two.png", two)))).tree();
        final JsonNode big = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "big.png", large)))).tree();
        final String readme = this.files(this.owner).get("readme.md").get("id").stringValue();

        final Batch originals = this.batch(this.owner, List.of(id(first), id(second), readme,
                UUID.randomUUID().toString(), id(first)), null);

        assertThat(originals.index().get("files").size()).isEqualTo(2);
        assertThat(originals.file(id(first))).isEqualTo(one);
        assertThat(originals.file(id(second))).isEqualTo(two);
        assertThat(originals.index().get("files").get(0).get("preview").booleanValue()).isFalse();
        assertThat(originals.index().get("skipped").size()).isEqualTo(1);
        assertThat(originals.index().get("skipped").get(0).get("id").stringValue()).isEqualTo(readme);
        assertThat(originals.index().get("skipped").get(0).get("reason").stringValue()).isEqualTo("not-image");

        final Batch pending = this.batch(this.owner, List.of(id(big), id(first)), 64);

        assertThat(pending.index().get("skipped").get(0).get("id").stringValue()).isEqualTo(id(big));
        assertThat(pending.index().get("skipped").get(0).get("reason").stringValue()).as("a batch never decodes")
                .isEqualTo("pending");
        assertThat(pending.file(id(first))).isEqualTo(one);
        assertThat(this.owner.fetch("GET", this.project + "/assets/" + id(big) + "/revisions/1/preview?size=64", null,
                Map.of()).statusCode()).isEqualTo(200);
        final Batch previews = this.batch(this.owner, List.of(id(big), id(first)), 64);

        assertThat(read(previews.file(id(big))).getWidth()).isEqualTo(64);
        assertThat(previews.index().get("files").get(0).get("preview").booleanValue()).isTrue();
        assertThat(previews.file(id(first))).as("an image no larger than the preview is its own").isEqualTo(one);
        assertThat(this.owner.send("POST", this.project + "/assets/batch", HttpTestClient.json(Map.of("files",
                List.of()))).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("deleting a folder keeping its contents moves its files up, and the undo moves them back")
    void movesUpWithTheContents() {
        final String deep = this.folderId("Deep");
        final long version = this.folderVersion(deep);

        final JsonNode deleted = this.owner.send("DELETE", this.project + "/folders/" + deep + "?mode=KEEP&version="
                + version, null).tree();
        assertThat(this.files(this.owner).get("sketch.svg").get("folder").stringValue())
                .isEqualTo(this.folderId("Art"));
        assertThat(this.kinds()).as("the file's move is in the history").contains("FILE_MOVED");
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deleted.get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);
        assertThat(this.files(this.owner).get("sketch.svg").get("folder").stringValue()).isEqualTo(deep);
    }

    @Test
    @DisplayName("deleting a folder with everything takes its files along with their revisions, and the undo brings "
            + "them back")
    void goesAndComesBackWithEverything() {
        final String art = this.folderId("Art");
        final JsonNode logo = this.files(this.owner).get("logo.png");
        final String path = this.project + "/assets/" + logo.get("id").stringValue();
        assertThat(this.owner.upload(path + "/revisions?version=0", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "logo.png", png(8, 8))))).status()).isEqualTo(201);

        final JsonNode deleted = this.owner.send("DELETE", this.project + "/folders/" + art + "?mode=EVERYTHING"
                + "&version=" + this.folderVersion(art), null).tree();
        assertThat(this.files(this.owner).keySet()).containsExactly("readme.md");
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deleted.get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);

        final Map<String, JsonNode> files = this.files(this.owner);
        assertThat(files.keySet()).containsExactlyInAnyOrder("logo.png", "sketch.svg", "readme.md");
        assertThat(files.get("logo.png").get("revisions").intValue()).isEqualTo(2);
        assertThat(new String(this.owner.fetch("GET", path + "/revisions/1/content", null, Map.of()).body(),
                StandardCharsets.UTF_8)).isEqualTo("PNG");
    }

    @Test
    @DisplayName("a deleted file goes to the trash with its content and comes back with it")
    void keepsContentOfADeletedFile() {
        final byte[] image = png(10, 10);
        final JsonNode added = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "gone.png", image)))).tree();
        final String path = this.project + "/assets/" + id(added);

        final HttpTestClient.Answer stale = this.owner.send("DELETE", path + "?version=7", null);
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", path + "?version=0", null);

        assertThat(stale.status()).as("a deletion is based on the version read").isEqualTo(409);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(deleted.tree().get("files").intValue()).isEqualTo(1);
        assertThat(this.files(this.owner)).doesNotContainKey("gone.png");
        assertThat(this.owner.send("POST", this.project + "/entries/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);
        assertThat(this.files(this.owner)).containsKey("gone.png");
        assertThat(this.owner.fetch("GET", path + "/revisions/1/content", null, Map.of()).body()).isEqualTo(image);
    }

    @Test
    @DisplayName("a folder's contents count the files in it and below it that the person sees")
    void countsFiles() {
        final String art = this.folderId("Art");
        final HttpTestClient editor = this.member("ella", "EDITOR");

        final JsonNode all = this.owner.send("GET", this.project + "/folders/" + art + "/contents", null).tree();
        assertThat(all.get("files").intValue()).isEqualTo(2);
        assertThat(all.get("documents").intValue()).isZero();
        assertThat(all.get("folders").intValue()).isEqualTo(1);
        this.restrictView(this.folderId("Deep"));
        final JsonNode seen = editor.send("GET", this.project + "/folders/" + art + "/contents", null).tree();
        assertThat(seen.get("files").intValue()).as("the hidden folder's file is not counted").isEqualTo(1);
        assertThat(seen.get("folders").intValue()).isZero();
    }

    @Test
    @DisplayName("files count toward the path limits: renaming a folder above one, the violations, the switch")
    void keepsFilesWithinTheLimits() {
        String parent = null;
        for (int level = 1; level <= 12; level++) {
            final Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", "Level " + (level < 10 ? "0" : "") + level + " xxxxx");
            body.put("parent", parent);
            final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                    HttpTestClient.json(body));
            assertThat(created.status()).as(created.body()).isEqualTo(201);
            parent = created.tree().get("id").stringValue();
        }
        final JsonNode readme = this.files(this.owner).get("readme.md");
        final HttpTestClient.Answer moved = this.owner.send("PATCH", this.project + "/assets/" + readme.get("id")
                .stringValue(), HttpTestClient.json(Map.of("folder", parent, "version", 0)));
        assertThat(moved.status()).as("179 characters of folders and readme.md fit: " + moved.body()).isEqualTo(200);
        final String top = this.folderId("Level 01 xxxxx");

        final HttpTestClient.Answer renamed = this.owner.send("PATCH", this.project + "/folders/" + top,
                HttpTestClient.json(Map.of("name", "Level 01 xxxxx and twelve!", "version", 0)));
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(422);
        assertThat(renamed.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:path-limit");
        final JsonNode place = renamed.tree().get("places").get(0);
        assertThat(renamed.tree().get("places").size()).as("only the file breaks a limit").isEqualTo(1);
        assertThat(place.get("path").stringValue()).startsWith("Level 01 xxxxx and twelve!/").endsWith("/readme.md");
        assertThat(place.get("kind").stringValue()).isEqualTo("too-long");
        assertThat(place.get("value").intValue()).isEqualTo(201);
        assertThat(place.get("limit").intValue()).isEqualTo(200);
        assertThat(renamed.tree().get("more").intValue()).isZero();

        assertThat(this.owner.send("PUT", this.project + "/path-limits", HttpTestClient.json(Map.of("lifted", true,
                "acknowledged", true))).status()).isEqualTo(200);
        assertThat(this.owner.send("PATCH", this.project + "/folders/" + top, HttpTestClient.json(Map.of("name",
                "Level 01 xxxxx and twelve!", "version", 0))).status()).isEqualTo(200);
        final JsonNode violations = this.owner.send("GET", this.project + "/path-limits/violations", null).tree();
        assertThat(violations.size()).isEqualTo(1);
        assertThat(violations.get(0).get("entry").stringValue()).isEqualTo("file");
        assertThat(violations.get(0).get("folder").booleanValue()).isFalse();
        assertThat(violations.get(0).get("name").stringValue()).isEqualTo("readme.md");
        assertThat(violations.get(0).get("kind").stringValue()).isEqualTo("too-long");
        assertThat(violations.get(0).get("value").intValue()).isEqualTo(201);
        assertThat(violations.get(0).get("limit").intValue()).isEqualTo(200);
        assertThat(violations.get(0).get("problem").stringValue()).startsWith("has an exported path of 201");
        final HttpTestClient.Answer back = this.owner.send("PUT", this.project + "/path-limits",
                HttpTestClient.json(Map.of("lifted", false)));
        assertThat(back.status()).isEqualTo(409);
        assertThat(back.detail()).startsWith("1 folder, document or file breaks the limits");
        assertThat(back.tree().get("places").get(0).get("path").stringValue()).endsWith("/readme.md");
    }

    @Test
    @DisplayName("a replacement keeps the file's name, also when the picked file's name is no name of the tree")
    void replacesWithAnyFileName() {
        final JsonNode added = this.owner.upload(this.project + "/assets", multipartType(), multipart(Map.of(),
                List.of(new Part("file", "hero.png", png(8, 8))))).tree();
        final String path = this.project + "/assets/" + id(added);
        final String odd = "x".repeat(140) + ".png";

        final HttpTestClient.Answer replaced = this.owner.upload(path + "/revisions?version=0", multipartType(),
                multipart(Map.of(), List.of(new Part("file", odd, png(8, 9)))));

        assertThat(replaced.status()).as(replaced.body()).isEqualTo(201);
        assertThat(replaced.tree().get("name").stringValue()).isEqualTo("hero.png");
        assertThat(this.owner.send("GET", path + "/revisions", null).tree().get(0).get("originalName").stringValue())
                .isEqualTo("hero.png");
    }

    @Test
    @DisplayName("an upload of more than 2,000 files is refused before anything is stored")
    void refusesTooManyFiles() {
        final List<Part> parts = new ArrayList<>();
        for (int index = 0; index <= 2000; index++) {
            parts.add(new Part("files", "f" + index + ".txt", new byte[] {(byte) index}));
        }
        final long before = this.owner.send("GET", this.project + "/storage", null).tree().get("contents").longValue();

        final HttpTestClient.Answer refused = this.owner.upload(this.project + "/assets/many", multipartType(),
                multipart(Map.of(), parts));

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.detail()).contains("2000");
        assertThat(this.owner.send("GET", this.project + "/storage", null).tree().get("contents").longValue())
                .isEqualTo(before);
    }

    /**
     * Lists the files someone sees, by name.
     *
     * @param who the browser
     * @return the files
     */
    @NotNull
    private Map<String, JsonNode> files(@NotNull final HttpTestClient who) {
        final HttpTestClient.Answer answer = who.send("GET", this.project + "/assets", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final Map<String, JsonNode> files = new LinkedHashMap<>();
        answer.tree().forEach(file -> files.put(file.get("name").stringValue(), file));
        return files;
    }

    /**
     * Returns the address of a revision's content.
     *
     * @param file     the file as listed
     * @param revision the revision's number
     * @return the address
     */
    @NotNull
    private String content(@NotNull final JsonNode file, final int revision) {
        return this.project + "/assets/" + id(file) + "/revisions/" + revision + "/content";
    }

    /**
     * Asks for a batch and splits its answer.
     *
     * @param who     the browser
     * @param ids     the files
     * @param preview the preview size, or {@code null}
     * @return the answer
     */
    @NotNull
    private Batch batch(@NotNull final HttpTestClient who, @NotNull final List<String> ids,
                        @Nullable final Integer preview) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("files", ids.stream().map(id -> Map.of("id", id)).toList());
        body.put("preview", preview);
        final HttpResponse<byte[]> answer = who.fetch("POST", this.project + "/assets/batch",
                HttpTestClient.json(body), Map.of());
        assertThat(answer.statusCode()).as(new String(answer.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(header(answer, "X-Content-Type-Options")).isEqualTo("nosniff");
        final ByteBuffer bytes = ByteBuffer.wrap(answer.body());
        final int length = bytes.getInt();
        final byte[] index = new byte[length];
        bytes.get(index);
        return new Batch(MAPPER.readTree(index), bytes.slice().asReadOnlyBuffer());
    }

    /**
     * Lists the kinds of the project's recorded changes.
     *
     * @return the kinds, newest first
     */
    @NotNull
    private List<String> kinds() {
        final List<String> kinds = new ArrayList<>();
        this.owner.send("GET", "/api/v1/changes?limit=200&projectId=" + this.project.substring(
                this.project.lastIndexOf('/') + 1), null).tree().values()
                .forEach(change -> kinds.add(change.get("kind").stringValue()));
        return kinds;
    }

    /**
     * Finds a folder by name.
     *
     * @param name the name
     * @return its id
     */
    @NotNull
    private String folderId(@NotNull final String name) {
        final List<String> found = new ArrayList<>();
        this.owner.send("GET", this.project + "/folders", null).tree().get("folders").forEach(folder -> {
            if (folder.get("name").stringValue().equals(name)) {
                found.add(folder.get("id").stringValue());
            }
        });
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    /**
     * Reads a folder's version.
     *
     * @param id the folder
     * @return its version
     */
    private long folderVersion(@NotNull final String id) {
        final long[] version = {-1};
        this.owner.send("GET", this.project + "/folders", null).tree().get("folders").forEach(folder -> {
            if (folder.get("id").stringValue().equals(id)) {
                version[0] = folder.get("version").longValue();
            }
        });
        return version[0];
    }

    /**
     * Adds a member with a role.
     *
     * @param name the name's start
     * @param role the role
     * @return their browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + this.run);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name + this.run,
                HttpTestClient.json(Map.of("role", role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Restricts who sees a folder to the project's owners and administrators.
     *
     * @param folder the folder's id
     */
    private void restrictView(@NotNull final String folder) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("view", Map.of("restricted", true, "people", List.of()));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Returns the content type of the multipart bodies this test sends.
     *
     * @return the type with its boundary
     */
    @NotNull
    private String multipartType() {
        return "multipart/form-data; boundary=f" + this.run;
    }

    /**
     * Builds a multipart body of fields and files with the boundary of {@link #multipartType()}.
     *
     * @param fields the text fields
     * @param files  the files
     * @return the body
     */
    @NotNull
    private byte[] multipart(@NotNull final Map<String, String> fields, @NotNull final List<Part> files) {
        final String boundary = "f" + this.run;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey()
                    + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        for (final Part file : files) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + file.field()
                    + "\"; filename=\"" + file.name() + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            body.writeBytes(file.bytes());
            body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Returns the id of a file as listed.
     *
     * @param file the file
     * @return its id
     */
    @NotNull
    private static String id(@NotNull final JsonNode file) {
        return file.get("id").stringValue();
    }

    /**
     * Returns a response header.
     *
     * @param response the response
     * @param name     the header's name
     * @return its first value, empty if there is none
     */
    @NotNull
    private static String header(@NotNull final HttpResponse<byte[]> response, @NotNull final String name) {
        return response.headers().firstValue(name).orElse("");
    }

    /**
     * Writes a PNG with a gradient, so its bytes differ by size.
     *
     * @param width  the width
     * @param height the height
     * @return the PNG
     */
    @NotNull
    private static byte[] png(final int width, final int height) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final Random random = new Random(width * 31L + height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, new Color(x * 255 / width, y * 255 / height, random.nextInt(256), 255).getRGB());
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }

    /**
     * Decodes an image.
     *
     * @param bytes the image
     * @return the decoded image
     */
    @NotNull
    private static BufferedImage read(@NotNull final byte[] bytes) {
        try {
            final BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            assertThat(image).isNotNull();
            return image;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Joins byte arrays.
     *
     * @param parts the arrays
     * @return the joined bytes
     */
    @NotNull
    private static byte[] concat(@NotNull final byte[]... parts) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (final byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    /**
     * Returns the SHA-256 of bytes in hex.
     *
     * @param bytes the bytes
     * @return the hash
     */
    @NotNull
    private static String sha256(@NotNull final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Builds the multipart body of an import of files.
     *
     * @param boundary the boundary
     * @param upload   the ZIP bytes
     * @param choices  the choices as JSON, or {@code null}
     * @return the body
     */
    @NotNull
    private static byte[] importBody(@NotNull final String boundary,
                                     @NotNull final byte[] upload,
                                     @Nullable final String choices) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"f.zip\"\r\n"
                + "Content-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(upload);
        if (choices != null) {
            body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"choices\"\r\n\r\n"
                    + choices).getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Writes a ZIP of text files.
     *
     * @param files the texts by path
     * @return the ZIP bytes
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, String> files) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    /**
     * A file of a multipart body.
     *
     * @param field the part's field name
     * @param name  the file name
     * @param content the bytes, read only
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Part(@NotNull String field, @NotNull String name, @NotNull ByteBuffer content) {

        /**
         * Creates a part from bytes.
         *
         * @param field the part's field name
         * @param name  the file name
         * @param bytes the bytes
         */
        Part(@NotNull final String field, @NotNull final String name, @NotNull final byte[] bytes) {
            this(field, name, ByteBuffer.wrap(bytes.clone()).asReadOnlyBuffer());
        }

        /**
         * Returns a copy of the bytes.
         *
         * @return the bytes
         */
        @NotNull
        byte[] bytes() {
            final byte[] copy = new byte[this.content.remaining()];
            this.content.duplicate().get(copy);
            return copy;
        }
    }

    /**
     * A batch answer, split into its index and the bytes after it.
     *
     * @param index the index
     * @param rest  the bytes after the index, read only
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Batch(@NotNull JsonNode index, @NotNull ByteBuffer rest) {

        /**
         * Returns the bytes of a file of the batch.
         *
         * @param id the file
         * @return its bytes
         */
        @NotNull
        byte[] file(@NotNull final String id) {
            for (final JsonNode part : this.index.get("files")) {
                if (part.get("id").stringValue().equals(id)) {
                    final int offset = (int) part.get("offset").longValue();
                    final byte[] bytes = new byte[(int) part.get("length").longValue()];
                    this.rest.duplicate().position(offset).get(bytes);
                    return bytes;
                }
            }
            throw new AssertionError("The batch has no file " + id);
        }
    }
}
