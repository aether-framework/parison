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

package de.splatgames.parison.server.platform.modules.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Starts the server with the Translation module installed and checks the module list over real HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ModulesEndpointTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("GET /api/v1/modules lists the Cutscenes, Dialogs, Map and Characters modules, then the Translation "
            + "module as active with its document type, its work queues, its activities and its UI, then the World "
            + "module")
    void listsModules() {
        final HttpTestClient.Answer response = this.get("/api/v1/modules");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).matches("\\[\\{\"file\":\"parison-module-cutscene\\.jar\",\"state\":"
                + "\"ACTIVE\",\"id\":\"core\\.cutscene\",\"version\":\"[^\"]+\",\"displayName\":\"Cutscenes\".*"
                + "\"extensionPoints\":\\[\"core\\.cutscene/steps@1\",\"core\\.cutscene/formats@1\"].*\\},"
                + "\\{\"file\":\"parison-module-dialog\\.jar\",\"state\":"
                + "\"ACTIVE\",\"id\":\"core\\.dialog\",\"version\":\"[^\"]+\",\"displayName\":\"Dialogs\".*"
                + "\"extensionPoints\":\\[\"core\\.dialog/nodes@1\"].*\\},"
                + "\\{\"file\":\"parison-module-map\\.jar\",\"state\":\"ACTIVE\","
                + "\"id\":\"core\\.map\".*\\},"
                + "\\{\"file\":\"parison-module-npc\\.jar\",\"state\":\"ACTIVE\",\"id\":\"core\\.npc\".*\\},"
                + "\\{\"file\":\"parison-module-story\\.jar\",\"state\":\"ACTIVE\",\"id\":\"core\\.story\".*\\},"
                + "\\{\"file\":\"parison-module-translation\\.jar\",\"state\":\"ACTIVE\","
                + "\"id\":\"core\\.translation\",\"version\":\"0\\.1\\.0\",\"displayName\":\"Translation\","
                + "\\Q"
                + "\"displayNames\":{\"de\":\"Übersetzung\",\"ja\":\"翻訳\"},\"icon\":\"languages\","
                + "\"description\":{\"text\":\"The texts of your game in every language, and what is "
                + "left to translate\",\"translations\":{\"de\":\"Die Texte deines Spiels in jeder "
                + "Sprache und was noch zu übersetzen ist\",\"ja\":\"ゲームのテキストを各言語で管理し、翻訳の残りを把握します\"}},"
                + "\"problems\":[],\"documents\":[{\"name\":\"table\",\"dataVersion\":5,\"formats\":[\"csv\","
                + "\"yaml-per-locale\"],\"displayName\":{\"text\":\"Translation table\","
                + "\"translations\":{\"de\":\"Übersetzungstabelle\",\"ja\":\"翻訳テーブル\"}},"
                + "\"description\":{\"text\":\"Keys with their texts in each language, for one part of "
                + "the game\",\"translations\":{\"de\":\"Schlüssel mit ihren Texten in jeder Sprache, "
                + "für einen Teil des Spiels\",\"ja\":\"ゲームの一部分のキーと、各言語のテキスト\"}},"
                + "\"formatDetails\":[{\"name\":\"csv\",\"displayName\":{\"text\":\"CSV (one table)\","
                + "\"translations\":{\"de\":\"CSV (eine Tabelle)\",\"ja\":\"CSV（1つの表）\"}},"
                + "\"description\":{\"text\":\"One file with a column per language, for spreadsheets "
                + "and translators; it can be read back\",\"translations\":{\"de\":\"Eine Datei mit "
                + "einer Spalte je Sprache, für Tabellenkalkulationen und Übersetzer; sie lässt "
                + "sich wieder einlesen\",\"ja\":\"言語ごとに列を持つ1つのファイル。表計算ソフトや翻訳者向けで、読み込み直すこともできます\"}},"
                + "\"extension\":\".csv\"},"
                + "{\"name\":\"yaml-per-locale\",\"displayName\":{\"text\":\"YAML (one file per language)\","
                + "\"translations\":{\"de\":\"YAML (eine Datei je Sprache)\",\"ja\":\"YAML（言語ごとに1ファイル）\"}},"
                + "\"description\":{\"text\":\"One file per language with each key and its text, as "
                + "game engines read them\",\"translations\":{\"de\":\"Eine Datei je Sprache mit jedem "
                + "Schlüssel und seinem Text, so wie Spiel-Engines sie lesen\","
                + "\"ja\":\"言語ごとに、キーとテキストを並べたファイル。ゲームエンジンが読み込む形式です\"}}}]"
                + ",\"queues\":[{\"id\":\"to-translate\",\"name\":{\"text\":\"To translate\","
                + "\"translations\":{\"de\":\"Zu übersetzen\",\"ja\":\"未翻訳\"}},\"state\":\"MISSING\","
                + "\"activities\":[\"translate\"]},{\"id\":\"outdated\",\"name\":{\"text\":\"Outdated\","
                + "\"translations\":{\"de\":\"Veraltet\",\"ja\":\"要更新\"}},\"state\":\"ATTENTION\","
                + "\"activities\":[\"translate\"]},{\"id\":\"needs-review\",\"name\":{\"text\":\"Needs review\","
                + "\"translations\":{\"de\":\"Zu prüfen\",\"ja\":\"要レビュー\"}},\"state\":\"IN_PROGRESS\","
                + "\"activities\":[\"review\"]},{\"id\":\"problems\",\"name\":{\"text\":\"Problems\","
                + "\"translations\":{\"de\":\"Probleme\",\"ja\":\"問題あり\"}},\"state\":\"PROBLEM\","
                + "\"activities\":[\"translate\",\"review\"]},{\"id\":\"to-write\",\"name\":{\"text\":"
                + "\"Source to write\",\"translations\":{\"de\":\"Ausgangstext zu schreiben\",\"ja\":\"原文が未作成\"}},"
                + "\"state\":\"MISSING\",\"activities\":[\"write-source\"]},{\"id\":\"made-outdated\",\"name\":"
                + "{\"text\":\"Made translations outdated\",\"translations\":{\"de\":\"Übersetzungen veraltet\","
                + "\"ja\":\"翻訳が要更新に\"}},\"state\":\"ATTENTION\",\"activities\":[\"write-source\"]},"
                + "{\"id\":\"without-note\",\"name\":{\"text\":\"Notes to write\",\"translations\":{\"de\":"
                + "\"Notizen zu schreiben\",\"ja\":\"メモが未作成\"}},\"state\":\"MISSING\","
                + "\"activities\":[\"write-source\"],\"exclusive\":true},"
                + "{\"id\":\"source-problems\",\"name\":{\"text\":\"Problems in the source\",\"translations\":"
                + "{\"de\":\"Probleme im Ausgangstext\",\"ja\":\"原文の問題\"}},\"state\":\"PROBLEM\","
                + "\"activities\":[\"write-source\"]}],\"namedAfterModules\":true}],"
                + "\\E"
                + "\"warnings\":\\[],"
                + "\"ui\":\\{\"entry\":\"/modules/core\\.translation/0\\.1\\.0-[0-9a-f]{8}/entry-[A-Za-z0-9_-]+\\.js\","
                + "\"styles\":\\[[^]]*],\"sdk\":\"0\\.1\\.0\",\"development\":false,\"documents\":\\{\"table\":5}},"
                + "\"sha256\":\"[0-9a-f]{64}\",\"installedAt\":\"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z\","
                + "\\Q"
                + "\"activities\":[{\"id\":\"translate\",\"displayName\":{\"text\":\"Translate\",\"translations\":"
                + "{\"de\":\"Übersetzen\",\"ja\":\"翻訳する\"}},\"description\":{\"text\":\"Bring the game's texts "
                + "into your language\",\"translations\":{\"de\":\"Die Texte des Spiels in deine Sprache bringen\","
                + "\"ja\":\"ゲームのテキストを自分の言語に翻訳します\"}},\"areas\":[\"table\"],\"perLanguage\":true,"
                + "\"illustration\":\"translate\",\"demo\":\"translate\"},"
                + "{\"id\":\"review\",\"displayName\":{\"text\":\"Review translations\",\"translations\":{\"de\":"
                + "\"Übersetzungen prüfen\",\"ja\":\"翻訳をレビューする\"}},\"description\":{\"text\":\"Check the "
                + "translations of your language, approve them or send them back\",\"translations\":{\"de\":"
                + "\"Die Übersetzungen deiner Sprache prüfen, freigeben oder zurückgeben\",\"ja\":"
                + "\"自分の言語の翻訳を確認し、承認または差し戻します\"}},\"areas\":[\"table\"],\"perLanguage\":true,"
                + "\"illustration\":\"review\",\"demo\":\"review\"},"
                + "{\"id\":\"write-source\",\"displayName\":{\"text\":\"Write the source texts\",\"translations\":"
                + "{\"de\":\"Ausgangstexte schreiben\",\"ja\":\"原文を書く\"}},\"description\":{\"text\":\"Write and "
                + "change the texts translators start from, with notes on what they mean\",\"translations\":"
                + "{\"de\":\"Die Texte schreiben und ändern, von denen Übersetzer ausgehen, mit Notizen zu ihrer "
                + "Bedeutung\",\"ja\":\"翻訳の元になるテキストを書き、意味を伝えるメモを添えます\"}},"
                + "\"areas\":[\"table\"],\"perLanguage\":false,\"inSourceLanguage\":true,"
                + "\"illustration\":\"write-source\",\"demo\":\"write-source\"}],"
                + "\"extensionPoints\":[\"core.translation/export-columns@1\",\"core.translation/speakers@1\","
                + "\"core.translation/text-owners@1\"],"
                + "\"illustrations\":[{\"name\":\"translate\",\"url\":"
                + "\"/api/v1/modules/core.translation/illustrations/translate\",\"scene\":true},"
                + "{\"name\":\"review\",\"url\":\"/api/v1/modules/core.translation/illustrations/review\","
                + "\"scene\":true},{\"name\":\"write-source\",\"url\":"
                + "\"/api/v1/modules/core.translation/illustrations/write-source\",\"scene\":true},"
                + "{\"name\":\"translation\",\"url\":"
                + "\"/api/v1/modules/core.translation/illustrations/translation\",\"scene\":false}],"
                + "\"coverIllustration\":\"translation\"},"
                + "\\E"
                + "\\{\"file\":\"parison-module-world\\.jar\",\"state\":\"ACTIVE\",\"id\":\"core\\.world\".*\\}]");
    }

    @Test
    @DisplayName("GET /api/v1/modules/names names every module the server loaded, with its translations")
    void listsModuleNames() {
        final HttpTestClient.Answer response = new HttpTestClient(this.port).loginAsAdministrator()
                .send("GET", "/api/v1/modules/names", null);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("{\"id\":\"core.translation\",\"displayName\":\"Translation\","
                + "\"displayNames\":{\"de\":\"Übersetzung\",\"ja\":\"翻訳\"}}");
    }

    @Test
    @DisplayName("GET /api/v1/modules/names needs a session")
    void namesNeedASession() {
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/modules/names", null).status())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("the OpenAPI document describes the module list")
    void openApiDescribesModules() {
        assertThat(this.get("/v3/api-docs").body())
                .contains("\"/api/v1/modules\"")
                .contains("\"summary\":\"Lists the installed modules\"")
                .contains("\"ModuleInfo\"")
                .contains("\"/api/v1/modules/names\"")
                .contains("\"ModuleName\"");
    }

    /**
     * Sends a GET request as the administrator.
     *
     * @param path the absolute path of the request
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer get(@NotNull final String path) {
        return new HttpTestClient(this.port).loginAsAdministrator().send("GET", path, null);
    }
}
