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

package de.splatgames.parison.translation;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.activity.ActivityDefinition;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.media.Illustration;
import de.splatgames.parison.module.api.media.IllustrationDefinition;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.work.ProgressFacet;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Checks the declaration of the Translation module and the stored form of its table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TranslationModuleTest {

    @Test
    @DisplayName("the declaration is valid and produces the expected manifest, with names in three languages")
    void declarationIsValid() {
        final ModuleDefinition definition = ModuleDefinition.of(new TranslationModule());

        assertThat(ModuleManifest.of(definition, TranslationModule.class).toJson()).isEqualTo("""
                {
                  "formatVersion" : 3,
                  "id" : "core.translation",
                  "version" : "0.1.0",
                  "displayName" : "Translation",
                  "icon" : "languages",
                  "requiresHost" : "^0.1",
                  "dependencies" : [ ],
                  "documents" : [ {
                    "name" : "table",
                    "dataVersion" : 5,
                    "formats" : [ "csv", "yaml-per-locale" ],
                    "displayName" : {
                      "text" : "Translation table",
                      "translations" : {
                        "de" : "Übersetzungstabelle",
                        "ja" : "翻訳テーブル"
                      }
                    },
                    "description" : {
                      "text" : "Keys with their texts in each language, for one part of the game",
                      "translations" : {
                        "de" : "Schlüssel mit ihren Texten in jeder Sprache, für einen Teil des Spiels",
                        "ja" : "ゲームの一部分のキーと、各言語のテキスト"
                      }
                    },
                    "formatDetails" : [ {
                      "name" : "csv",
                      "displayName" : {
                        "text" : "CSV (one table)",
                        "translations" : {
                          "de" : "CSV (eine Tabelle)",
                          "ja" : "CSV（1つの表）"
                        }
                      },
                      "description" : {
                        "text" : "One file with a column per language, for spreadsheets and translators; it can be \
                read back",
                        "translations" : {
                          "de" : "Eine Datei mit einer Spalte je Sprache, für Tabellenkalkulationen und Übersetzer; \
                sie lässt sich wieder einlesen",
                          "ja" : "言語ごとに列を持つ1つのファイル。表計算ソフトや翻訳者向けで、読み込み直すこともできます"
                        }
                      }
                    }, {
                      "name" : "yaml-per-locale",
                      "displayName" : {
                        "text" : "YAML (one file per language)",
                        "translations" : {
                          "de" : "YAML (eine Datei je Sprache)",
                          "ja" : "YAML（言語ごとに1ファイル）"
                        }
                      },
                      "description" : {
                        "text" : "One file per language with each key and its text, as game engines read them",
                        "translations" : {
                          "de" : "Eine Datei je Sprache mit jedem Schlüssel und seinem Text, so wie Spiel-Engines \
                sie lesen",
                          "ja" : "言語ごとに、キーとテキストを並べたファイル。ゲームエンジンが読み込む形式です"
                        }
                      }
                    } ],
                    "queues" : [ {
                      "id" : "to-translate",
                      "name" : {
                        "text" : "To translate",
                        "translations" : {
                          "de" : "Zu übersetzen",
                          "ja" : "未翻訳"
                        }
                      },
                      "state" : "MISSING",
                      "activities" : [ "translate" ]
                    }, {
                      "id" : "outdated",
                      "name" : {
                        "text" : "Outdated",
                        "translations" : {
                          "de" : "Veraltet",
                          "ja" : "要更新"
                        }
                      },
                      "state" : "ATTENTION",
                      "activities" : [ "translate" ]
                    }, {
                      "id" : "needs-review",
                      "name" : {
                        "text" : "Needs review",
                        "translations" : {
                          "de" : "Zu prüfen",
                          "ja" : "要レビュー"
                        }
                      },
                      "state" : "IN_PROGRESS",
                      "activities" : [ "review" ]
                    }, {
                      "id" : "problems",
                      "name" : {
                        "text" : "Problems",
                        "translations" : {
                          "de" : "Probleme",
                          "ja" : "問題あり"
                        }
                      },
                      "state" : "PROBLEM",
                      "activities" : [ "translate", "review" ]
                    }, {
                      "id" : "to-write",
                      "name" : {
                        "text" : "Source to write",
                        "translations" : {
                          "de" : "Ausgangstext zu schreiben",
                          "ja" : "原文が未作成"
                        }
                      },
                      "state" : "MISSING",
                      "activities" : [ "write-source" ]
                    }, {
                      "id" : "made-outdated",
                      "name" : {
                        "text" : "Made translations outdated",
                        "translations" : {
                          "de" : "Übersetzungen veraltet",
                          "ja" : "翻訳が要更新に"
                        }
                      },
                      "state" : "ATTENTION",
                      "activities" : [ "write-source" ]
                    }, {
                      "id" : "without-note",
                      "name" : {
                        "text" : "Notes to write",
                        "translations" : {
                          "de" : "Notizen zu schreiben",
                          "ja" : "メモが未作成"
                        }
                      },
                      "state" : "MISSING",
                      "activities" : [ "write-source" ]
                    }, {
                      "id" : "source-problems",
                      "name" : {
                        "text" : "Problems in the source",
                        "translations" : {
                          "de" : "Probleme im Ausgangstext",
                          "ja" : "原文の問題"
                        }
                      },
                      "state" : "PROBLEM",
                      "activities" : [ "write-source" ]
                    } ]
                  } ],
                  "entryPoint" : "de.splatgames.parison.translation.TranslationModule",
                  "displayNameTranslations" : {
                    "de" : "Übersetzung",
                    "ja" : "翻訳"
                  },
                  "description" : {
                    "text" : "The texts of your game in every language, and what is left to translate",
                    "translations" : {
                      "de" : "Die Texte deines Spiels in jeder Sprache und was noch zu übersetzen ist",
                      "ja" : "ゲームのテキストを各言語で管理し、翻訳の残りを把握します"
                    }
                  },
                  "activities" : [ {
                    "id" : "translate",
                    "displayName" : {
                      "text" : "Translate",
                      "translations" : {
                        "de" : "Übersetzen",
                        "ja" : "翻訳する"
                      }
                    },
                    "description" : {
                      "text" : "Bring the game's texts into your language",
                      "translations" : {
                        "de" : "Die Texte des Spiels in deine Sprache bringen",
                        "ja" : "ゲームのテキストを自分の言語に翻訳します"
                      }
                    },
                    "areas" : [ "table" ],
                    "perLanguage" : true
                  }, {
                    "id" : "review",
                    "displayName" : {
                      "text" : "Review translations",
                      "translations" : {
                        "de" : "Übersetzungen prüfen",
                        "ja" : "翻訳をレビューする"
                      }
                    },
                    "description" : {
                      "text" : "Check the translations of your language, approve them or send them back",
                      "translations" : {
                        "de" : "Die Übersetzungen deiner Sprache prüfen, freigeben oder zurückgeben",
                        "ja" : "自分の言語の翻訳を確認し、承認または差し戻します"
                      }
                    },
                    "areas" : [ "table" ],
                    "perLanguage" : true
                  }, {
                    "id" : "write-source",
                    "displayName" : {
                      "text" : "Write the source texts",
                      "translations" : {
                        "de" : "Ausgangstexte schreiben",
                        "ja" : "原文を書く"
                      }
                    },
                    "description" : {
                      "text" : "Write and change the texts translators start from, with notes on what they mean",
                      "translations" : {
                        "de" : "Die Texte schreiben und ändern, von denen Übersetzer ausgehen, mit Notizen zu ihrer \
                Bedeutung",
                        "ja" : "翻訳の元になるテキストを書き、意味を伝えるメモを添えます"
                      }
                    },
                    "areas" : [ "table" ],
                    "perLanguage" : false
                  } ],
                  "extensionPoints" : [ "core.translation/export-columns@1", "core.translation/speakers@1", \
                "core.translation/text-owners@1" ],
                  "apiPackages" : [ "de.splatgames.parison.translation.api" ],
                  "legal" : {
                    "license" : "Apache-2.0",
                    "copyright" : "2026 Splatgames.de Software and Contributors",
                    "thirdParty" : [ ],
                    "trademarks" : [ ],
                    "noticeTranslations" : { }
                  }
                }
                """);
    }

    @Test
    @DisplayName("declares the table's progress: one language facet per target locale, counted by state")
    void declaresProgress() {
        final DocumentDefinition<TranslationTable> table = ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow();

        assertThat(table.reportsProgress()).isTrue();
        assertThat(table.progressOf(Fixtures.table())).containsExactly(
                ProgressFacet.language("de", Map.of(ProgressState.DONE, 1, ProgressState.MISSING, 1)),
                ProgressFacet.language("ja", Map.of(ProgressState.DONE, 1, ProgressState.MISSING, 1)));
        assertThat(table.progressOf(Fixtures.stateful())).containsExactly(
                ProgressFacet.language("de", Map.of(ProgressState.DONE, 1, ProgressState.PROBLEM, 1,
                        ProgressState.IN_PROGRESS, 1)),
                ProgressFacet.language("ja", Map.of(ProgressState.IN_PROGRESS, 1, ProgressState.MISSING, 1,
                        ProgressState.ATTENTION, 1)));
    }

    @Test
    @DisplayName("declares translate and review per language and write-source in the source language, all on tables")
    void declaresActivities() {
        final ModuleDefinition module = ModuleDefinition.of(new TranslationModule());

        assertThat(module.activities()).extracting(ActivityDefinition::id)
                .containsExactly("translate", "review", "write-source");
        assertThat(module.activities()).allSatisfy(activity -> {
            assertThat(activity.areas()).containsExactly(TranslationModule.TABLE);
            assertThat(activity.displayName().translations()).containsOnlyKeys("de", "ja");
            assertThat(activity.description()).hasValueSatisfying(description ->
                    assertThat(description.translations()).containsOnlyKeys("de", "ja"));
        });
        assertThat(module.activities()).extracting(ActivityDefinition::perLanguage)
                .containsExactly(true, true, false);
        assertThat(module.activities()).extracting(ActivityDefinition::inSourceLanguage)
                .containsExactly(false, false, true);
        assertThat(module.activity("translate").orElseThrow().displayName())
                .isEqualTo(LocalizedText.of("Translate", Map.of("de", "Übersetzen", "ja", "翻訳する")));
    }

    @Test
    @DisplayName("each activity's card has its scene, the module its cover, and every file passes the check")
    void declaresIllustrations() {
        final ModuleTester tester = ModuleTester.of(TranslationModule.class);
        final ModuleDefinition module = tester.definition();
        final Map<String, Illustration> illustrations = tester.illustrations();

        assertThat(illustrations).containsOnlyKeys("translate", "review", "write-source", TranslationModule.COVER);
        assertThat(module.activities()).allSatisfy(activity ->
                assertThat(activity.illustration()).contains(activity.id()));
        assertThat(module.activities()).allSatisfy(activity ->
                assertThat(activity.demo()).contains(activity.id()));
        assertThat(module.coverIllustration()).contains(TranslationModule.COVER);
        assertThat(module.illustration(TranslationModule.COVER).orElseThrow().scene()).isFalse();

        final IllustrationDefinition translate = module.illustration("translate").orElseThrow();
        assertThat(illustrations.get("translate").layers())
                .containsExactly("cell-open", "cell-done", "carry", "draft");
        assertThat(translate.hiddenAtStart()).containsExactly("carry", "draft", "cell-done");
        assertThat(translate.stillAfter()).isEqualTo(translate.steps().size() - 2);

        final IllustrationDefinition review = module.illustration("review").orElseThrow();
        assertThat(illustrations.get("review").layers()).containsExactly("pending", "approved", "approve");
        assertThat(review.hiddenAtStart()).containsExactly("approved");

        final IllustrationDefinition write = module.illustration("write-source").orElseThrow();
        assertThat(illustrations.get("write-source").layers()).containsExactly("line-open", "written", "note");
        assertThat(write.hiddenAtStart()).containsExactly("written", "note");
        assertThat(module.illustrations()).allSatisfy(each -> {
            assertThat(each.millis()).isLessThanOrEqualTo(5000);
            if (each.scene()) {
                assertThat(each.stillAfter()).isLessThan(each.steps().size());
            }
        });
    }

    @Test
    @DisplayName("declares the table's own work queues instead of the defaults, and counts them on save")
    void declaresWork() {
        final DocumentDefinition<TranslationTable> table = ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow();

        assertThat(table.workQueues()).isEqualTo(TranslationWork.QUEUES);
        assertThat(table.workQueues()).extracting(WorkQueue::id).doesNotContain("missing", "in-progress",
                "attention", "problem");
        assertThat(table.workOf(Fixtures.stateful())).isEqualTo(TranslationWork.of(Fixtures.stateful()));
        assertThat(table.workOf(Fixtures.stateful())).contains(
                WorkCount.of("to-translate", WorkScope.language("ja"), 2),
                WorkCount.of("needs-review", WorkScope.language("de"), 1));
        assertThat(table.workOf(TranslationTable.empty())).isEmpty();
    }

    @Test
    @DisplayName("stores a table in the derived form and reads it back")
    void storesTables() {
        final DocumentDefinition<TranslationTable> table = ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow();

        final JsonNode stored = table.codec().encodeStart(JsonNodeOps.INSTANCE, Fixtures.table())
                .getOrThrow(AssertionError::new);

        assertThat(stored).hasToString("{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\",\"ja\"],\"entries\":["
                + "{\"id\":\"" + Fixtures.START_ID + "\",\"key\":\"menu.start\",\"texts\":{\"en\":{\"text\":"
                + "\"Start, now\"},\"de\":{\"text\":\"Los \\\"jetzt\\\"\"},\"ja\":{\"text\":\"スタート\"}},"
                + "\"note\":\"Main menu button\"},{\"id\":\"" + Fixtures.QUIT_ID + "\",\"key\":\"menu.quit\","
                + "\"texts\":{\"en\":{\"text\":\"Quit\"}}}]}");
        assertThat(table.codec().parse(JsonNodeOps.INSTANCE, stored).result()).hasValue(Fixtures.table());
        assertThat(table.newContent()).isEqualTo(TranslationTable.empty());
    }

    @Test
    @DisplayName("rejects stored data that breaks a table rule, naming the rule")
    void rejectsBrokenStoredData() {
        final DocumentDefinition<TranslationTable> table = ModuleDefinition.of(new TranslationModule())
                .document(TranslationModule.TABLE).orElseThrow();
        final JsonNode broken = JsonNodeOps.INSTANCE.set(table.codec().encodeStart(JsonNodeOps.INSTANCE,
                Fixtures.table()).getOrThrow(AssertionError::new), "sourceLocale", JsonNodeOps.INSTANCE
                .createString("fr"));

        assertThat(table.codec().parse(JsonNodeOps.INSTANCE, broken).error()).hasValue("TranslationTable rejected "
                + "the decoded values: The source locale fr is not one of the locales [en, de, ja]");
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("the module declares its license and copyright")
    void declaresItsLicense() {
        final de.splatgames.parison.module.api.legal.ModuleLegal legal =
                de.splatgames.parison.module.api.ModuleDefinition.of(new TranslationModule()).legal().orElseThrow();

        org.assertj.core.api.Assertions.assertThat(legal.license()).contains("Apache-2.0");
        org.assertj.core.api.Assertions.assertThat(legal.copyright())
                .contains("2026 Splatgames.de Software and Contributors");
    }
}
