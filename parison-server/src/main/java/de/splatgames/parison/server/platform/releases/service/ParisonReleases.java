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

package de.splatgames.parison.server.platform.releases.service;

import de.splatgames.parison.module.api.ParisonPlace;
import de.splatgames.parison.module.api.release.ChangeKind;
import de.splatgames.parison.module.api.release.ReleaseEntrySpec;
import de.splatgames.parison.module.api.release.ReleaseNotesSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Parison's own release notes: what changed in the shell and the server, told the way every module tells its news.
 *
 * <p>The rules are a module's: highlights only in feature releases, at most three of them, texts of at most 200
 * characters in English, German and Japanese, no module named. Parison has no activities and no document types, so
 * an entry is {@linkplain ReleaseEntrySpec#forEveryone() for everyone},
 * {@linkplain ReleaseEntrySpec#forAdministrators() for administrators}, or names no
 * audience and so concerns everyone in a project but viewers. Its "Show me" names one of Parison's places with
 * {@link ReleaseEntrySpec#opens(ParisonPlace)}, exactly as a module does.
 *
 * <p>Each release has a method of its own, called newest first from {@link #declare(ReleaseNotesSpec)}, so the history
 * stays readable as it grows. The pictures are files on the server's class path under
 * {@code META-INF/parison/illustrations/}, drawn in the style every module's pictures follow; the shell colors them
 * with its own identity color. The component is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReleaseOwners
 */
@Component
public class ParisonReleases implements ShellReleases {

    /**
     * Creates the declaration.
     */
    public ParisonReleases() {
        // Stateless.
    }

    /**
     * Declares Parison's releases.
     *
     * @param spec the specification to declare into
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    @Override
    public void declare(@NotNull final ReleaseNotesSpec spec) {
        Objects.requireNonNull(spec, "spec");
        declareFirstRelease(spec);
        declareSecurityRelease(spec);
    }

    /**
     * Declares the patch release that closes two weaknesses in the library that reads stored documents, and adds the
     * Docker image.
     *
     * <p>A patch release has no highlights, so every change is an entry; the administrators find them on the server's
     * page of modules, the weaknesses apart from the rest.
     *
     * @param spec the specification to declare into
     */
    private static void declareSecurityRelease(@NotNull final ReleaseNotesSpec spec) {
        spec.release("0.1.1")
                .on("2026-12-30")
                .headline("Two weaknesses closed, and a Docker image")
                .headline("de", "Zwei Schwachstellen geschlossen und ein Docker-Image")
                .headline("ja", "2つの脆弱性の修正と Docker イメージ")
                .lead("Data that is nested very deeply or repeats its parts very often can no longer exhaust the "
                        + "server, and Parison now runs from a Docker image as well.")
                .lead("de", "Sehr tief verschachtelte Daten oder Daten, die ihre Teile sehr oft wiederholen, "
                        + "können den Server nicht mehr erschöpfen, und Parison läuft jetzt auch aus einem "
                        + "Docker-Image.")
                .lead("ja", "非常に深く入れ子になったデータや、同じ部分を非常に多く繰り返すデータでサーバーが"
                        + "枯渇することはなくなりました。Parison は Docker イメージからも動かせます。")
                .entry(ChangeKind.SECURITY, "deep-data")
                    .title("Deeply nested data")
                    .title("de", "Tief verschachtelte Daten")
                    .title("ja", "深く入れ子になったデータ")
                    .in("server")
                    .text("Data whose lists and maps are nested very deeply or repeat very often could exhaust the "
                            + "server's memory or stack. Anyone who could send data to the server could cause it.")
                    .text("de", "Sehr tief verschachtelte oder sich sehr oft wiederholende Daten konnten den "
                            + "Speicher oder den Stack des Servers erschöpfen, ausgelöst von jedem, der ihm Daten "
                            + "schicken konnte.")
                    .text("ja", "リストやマップが非常に深く入れ子になったり非常に多く繰り返されたりするデータで、"
                            + "サーバーのメモリやスタックが枯渇するおそれがありました。サーバーにデータを送れる人なら"
                            + "誰でも引き起こせました。")
                    .forAdministrators()
                .and()
                .entry(ChangeKind.NEW, "docker-image")
                    .title("A Docker image")
                    .title("de", "Ein Docker-Image")
                    .title("ja", "Docker イメージ")
                    .in("server")
                    .text("Run Parison with PostgreSQL from the image ghcr.io/aether-framework/parison and the "
                            + "compose.yaml beside it, in Portainer as well.")
                    .text("de", "Starte Parison mit PostgreSQL aus dem Image ghcr.io/aether-framework/parison und der "
                            + "compose.yaml daneben, auch in Portainer.")
                    .text("ja", "イメージ ghcr.io/aether-framework/parison と付属の compose.yaml で、Parison を "
                            + "PostgreSQL とともに動かせます。Portainer でも使えます。")
                    .forAdministrators()
                .and()
                .entry(ChangeKind.FIXED, "recovery-beside")
                    .title("Recovery beside a running server")
                    .title("de", "Wiederherstellung neben einem laufenden Server")
                    .title("ja", "稼働中のサーバーの横での復旧")
                    .in("server")
                    .text("A recovery command on the host no longer removes the temporary files of a server running "
                            + "beside it.")
                    .text("de", "Ein Wiederherstellungsbefehl auf dem Host entfernt nicht mehr die temporären Dateien "
                            + "eines Servers, der daneben läuft.")
                    .text("ja", "ホストでの復旧コマンドが、横で稼働中のサーバーの一時ファイルを削除しなくなりました。")
                    .forAdministrators();
    }

    /**
     * Declares the first release: the server's people and sign-in, the setup of a project for each person, projects
     * worked on together, AI agents, and this news itself.
     *
     * <p>Its three highlights tell what everybody notices: signing in with a passkey, a project that is set up for
     * the work a person chose, and a new project in a few steps. Everything for the server's administrators is an
     * entry for them, shown on the server's page of modules.
     *
     * @param spec the specification to declare into
     */
    private static void declareFirstRelease(@NotNull final ReleaseNotesSpec spec) {
        spec.illustration("passkey-sign-in")
                .pointTo("passkey")
                .click()
                .swap("field-open", "field-done")
                .still()
                .hold(1800);
        spec.illustration("set-up-for-you")
                .pointTo("card-open")
                .click()
                .swap("card-open", "card-chosen")
                .hold(300)
                .swap("area-closed", "area")
                .still()
                .hold(1800);
        spec.illustration("first-project")
                .pointTo("tile-open")
                .click()
                .swap("tile-open", "tile-chosen")
                .still()
                .hold(1800);
        spec.area("sign-in").name("Sign-in and security").name("de", "Anmeldung und Sicherheit")
                .name("ja", "サインインとセキュリティ");
        spec.area("people").name("People and organizations").name("de", "Benutzer und Organisationen")
                .name("ja", "ユーザーと組織");
        spec.area("projects").name("Projects").name("de", "Projekte").name("ja", "プロジェクト");
        spec.area("agents").name("AI agents").name("de", "KI-Agenten").name("ja", "AI エージェント");
        spec.area("server").name("Running the server").name("de", "Den Server betreiben")
                .name("ja", "サーバーの運用");
        spec.screenshot("security-log")
                .alt("The security log with sign-ins and changes to accounts, each with its time and place")
                .alt("de", "Das Sicherheitsprotokoll mit Anmeldungen und Änderungen an Konten, jeweils mit Zeit und "
                        + "Ort")
                .alt("ja", "サインインとアカウントの変更を日時と場所とともに記録したセキュリティログ")
                .dark().languages("de", "ja");
        spec.screenshot("server-modules")
                .alt("Server, Modules with what the last restart changed and every module's version")
                .alt("de", "Server, Module mit dem, was der letzte Neustart geändert hat, und der Version jedes "
                        + "Moduls")
                .alt("ja", "前回の再起動での変更と各モジュールのバージョンを示す「サーバー」の「モジュール」")
                .dark().languages("de", "ja");
        spec.release("0.1.0")
                .on("2026-12-18")
                .headline("A workshop for your whole team, set up for each of them")
                .headline("de", "Eine Werkstatt für dein ganzes Team, für jeden eingerichtet")
                .headline("ja", "チーム全員のための、一人ひとりに合わせた作業場")
                .lead("Parison asks each person what they do and opens their work first, signs them in with a "
                        + "passkey or their studio's account, and tells them once what changed.")
                .lead("de", "Parison fragt jeden, was er macht, und zeigt seine Arbeit zuerst, meldet ihn mit "
                        + "Passkey oder dem Konto seines Studios an und sagt ihm einmal, was sich geändert hat.")
                .lead("ja", "Parison は一人ひとりに担当を尋ねて作業を最初に開き、パスキーやスタジオのアカウントで"
                        + "サインインさせ、変わったことを一度だけ伝えます。")
                .highlight("passkeys")
                    .title("Sign in with a passkey")
                    .title("de", "Mit einem Passkey anmelden")
                    .title("ja", "パスキーでサインイン")
                    .text("Add a passkey under Your account and sign in with your fingerprint, face or device PIN. "
                            + "An authenticator app adds a second step to your password.")
                    .text("de", "Füge unter Dein Konto einen Passkey hinzu und melde dich mit Fingerabdruck, "
                            + "Gesicht oder Geräte-PIN an. Eine Authenticator-App sichert dein Passwort mit einem "
                            + "zweiten Schritt ab.")
                    .text("ja", "「あなたのアカウント」でパスキーを追加すると、指紋・顔・デバイスの PIN でサインインできます。"
                            + "認証アプリを使えば、パスワードに2段階認証を加えられます。")
                    .illustration("passkey-sign-in")
                    .demo("add-passkey")
                    .in("sign-in")
                    .forEveryone()
                    .opens(ParisonPlace.ACCOUNT)
                .and()
                .highlight("set-up-for-you")
                    .title("Say what you do, and the project is set up for you")
                    .title("de", "Sag, was du machst, und das Projekt ist für dich eingerichtet")
                    .title("ja", "担当を選ぶと、プロジェクトがあなた向けに整います")
                    .text("When you join a project, Parison asks what you work on and in which language, then opens "
                            + "your areas and lists your work first.")
                    .text("de", "Wenn du einem Projekt beitrittst, fragt Parison, woran du arbeitest und in welcher "
                            + "Sprache, öffnet dann deine Bereiche und zeigt deine Arbeit zuerst.")
                    .text("ja", "プロジェクトに参加すると、Parison が担当する作業と言語を尋ね、あなたの領域を開いて、"
                            + "あなたの作業を最初に表示します。")
                    .illustration("set-up-for-you")
                    .demo("choose-activities")
                    .in("projects")
                    .opens(ParisonPlace.HOW_I_WORK)
                .and()
                .highlight("first-project")
                    .title("Set up a new project in a few steps")
                    .title("de", "Ein neues Projekt in wenigen Schritten einrichten")
                    .title("ja", "新しいプロジェクトを数ステップで準備")
                    .text("Name the project and choose what the game is made of and the languages it ships in. "
                            + "Parison turns on what fits and sets it up.")
                    .text("de", "Gib dem Projekt einen Namen und wähle, woraus das Spiel besteht und in welchen "
                            + "Sprachen es erscheint. Parison schaltet ein, was passt, und richtet es ein.")
                    .text("ja", "プロジェクトに名前を付け、ゲームの構成と対応言語を選ぶだけ。Parison が合うものを有効にして"
                            + "準備します。")
                    .illustration("first-project")
                    .demo("first-project")
                    .in("projects")
                    .forEveryone()
                .and()
                .entry(ChangeKind.NEW, "company-account")
                    .title("Sign in with your studio's account")
                    .title("de", "Mit dem Konto deines Studios anmelden")
                    .title("ja", "スタジオのアカウントでサインイン")
                    .in("sign-in")
                    .text("Where your server has a sign-in provider, connect your studio's account under Your "
                            + "account and sign in with it.")
                    .text("de", "Hat dein Server einen Anbieter für die Anmeldung, verbinde unter Dein Konto das "
                            + "Konto deines Studios und melde dich damit an.")
                    .text("ja", "サーバーにサインインのプロバイダーがあれば、「あなたのアカウント」でスタジオのアカウントを"
                            + "接続し、それでサインインできます。")
                    .forEveryone()
                    .opens(ParisonPlace.ACCOUNT)
                .and()
                .entry(ChangeKind.NEW, "organizations")
                    .title("Organizations and teams")
                    .title("de", "Organisationen und Teams")
                    .title("ja", "組織とチーム")
                    .in("people")
                    .text("Organizations hold a studio's members, teams and projects. A team added to a project "
                            + "gives everyone in it access with the team's role.")
                    .text("de", "Organisationen fassen die Mitglieder, Teams und Projekte eines Studios zusammen. Ein "
                            + "Team in einem Projekt gibt jedem seiner Mitglieder Zugriff mit der Rolle des Teams.")
                    .text("ja", "組織には、スタジオのメンバー、チーム、プロジェクトがまとまります。プロジェクトに追加した"
                            + "チームのメンバーは、チームの役割でアクセスできます。")
                    .forEveryone()
                    .opens(ParisonPlace.ORGANIZATIONS)
                .and()
                .entry(ChangeKind.NEW, "whats-new")
                    .title("What's new, once")
                    .title("de", "Neuigkeiten, einmal")
                    .title("ja", "新着情報を一度だけ")
                    .in("projects")
                    .text("After an update, Parison tells you once what changed in your work. You can turn the page "
                            + "off under Your account; the line on the start page stays.")
                    .text("de", "Nach einem Update sagt dir Parison einmal, was sich in deiner Arbeit geändert hat. "
                            + "Unter Dein Konto kannst du die Seite ausschalten; die Zeile auf der Startseite bleibt.")
                    .text("ja", "更新のあと、あなたの作業で変わったことを Parison が一度だけ伝えます。このページは"
                            + "「あなたのアカウント」でオフにでき、スタートページの一行は残ります。")
                    .forEveryone()
                    .opens(ParisonPlace.ACCOUNT)
                .and()
                .entry(ChangeKind.NEW, "sign-in-providers")
                    .title("Sign-in providers")
                    .title("de", "Anbieter für die Anmeldung")
                    .title("ja", "サインインのプロバイダー")
                    .in("sign-in")
                    .text("Connect a sign-in provider under Server, Sign-in, so people sign in with the account "
                            + "they already have at their studio, and choose who may use it.")
                    .text("de", "Verbinde unter Server, Anmeldung einen Anbieter, damit sich Benutzer mit dem Konto "
                            + "ihres Studios anmelden, und lege fest, wer ihn benutzen darf.")
                    .text("ja", "「サーバー」の「サインイン」でプロバイダーを接続すると、ユーザーはスタジオのアカウントで"
                            + "サインインできます。使える人も決められます。")
                    .forAdministrators()
                    .opens(ParisonPlace.SERVER_SIGN_IN)
                .and()
                .entry(ChangeKind.NEW, "second-factor-policy")
                    .title("A second factor for everyone who needs one")
                    .title("de", "Ein zweiter Faktor für alle, die einen brauchen")
                    .title("ja", "必要な人への2段階認証")
                    .in("sign-in")
                    .text("Require a second factor of administrators or of everyone in Server settings, with time "
                            + "to set it up.")
                    .text("de", "Verlange in den Servereinstellungen einen zweiten Faktor von Administratoren oder "
                            + "von allen Benutzern, mit einer Frist zum Einrichten.")
                    .text("ja", "「サーバー設定」で、サーバー管理者または全員に2段階認証を求められます。設定までの猶予も"
                            + "決められます。")
                    .forAdministrators()
                    .opens(ParisonPlace.SERVER_SETTINGS)
                .and()
                .entry(ChangeKind.NEW, "held-once")
                    .title("What a project holds once")
                    .title("de", "Was ein Projekt nur einmal hat")
                    .title("ja", "プロジェクトに1つだけのもの")
                    .in("projects")
                    .text("New document marks what your project holds only once, such as its world, and opens it "
                            + "instead of creating a second one.")
                    .text("de", "Neues Dokument zeigt, was dein Projekt nur einmal hat, etwa seine Welt, und öffnet "
                            + "es, statt ein zweites anzulegen.")
                    .text("ja", "「新規ドキュメント」では、ワールドのようにプロジェクトに1つだけのものに印が付き、2つ目を"
                            + "作る代わりにそれを開けます。")
                .and()
                .entry(ChangeKind.NEW, "people")
                    .title("The people of the server")
                    .title("de", "Die Benutzer des Servers")
                    .title("ja", "サーバーのユーザー")
                    .in("people")
                    .text("Server, People shows who can sign in, who is still waiting to join and whose access ends. "
                            + "Invite, reset a password or remove someone from there.")
                    .text("de", "Server, Benutzer zeigt, wer sich anmelden kann, wer noch auf den Beitritt wartet "
                            + "und wessen Zugang endet. Dort lädst du ein, setzt Passwörter zurück oder entfernst "
                            + "Benutzer.")
                    .text("ja", "「サーバー」の「ユーザー」には、サインインできる人、参加を待っている人、アクセスが終わる人が"
                            + "表示されます。招待、パスワードのリセット、削除もここから行えます。")
                    .forAdministrators()
                    .opens(ParisonPlace.SERVER_PEOPLE)
                .and()
                .feature(ChangeKind.NEW, "security-log")
                    .title("A security log")
                    .title("de", "Ein Sicherheitsprotokoll")
                    .title("ja", "セキュリティログ")
                    .in("sign-in")
                    .text("The security log shows who signed in and what changed in accounts, access and server "
                            + "settings, when and from where. Entries are kept for two years.")
                    .text("de", "Das Sicherheitsprotokoll zeigt, wer sich angemeldet hat und was sich an Konten, "
                            + "Zugriffen und Servereinstellungen geändert hat, wann und von wo. Einträge bleiben zwei "
                            + "Jahre.")
                    .text("ja", "セキュリティログには、誰がサインインしたか、アカウント・アクセス・サーバー設定で何が"
                            + "変わったかが、日時と場所とともに残ります。記録は2年間保存されます。")
                    .screenshot("security-log")
                    .forAdministrators()
                    .opens(ParisonPlace.SERVER_SECURITY_LOG)
                .and()
                .entry(ChangeKind.NEW, "module-enabling")
                    .title("Know what a module brings along")
                    .title("de", "Wissen, was ein Modul mitbringt")
                    .title("ja", "モジュールが一緒に持ち込むものがわかる")
                    .in("projects")
                    .text("Before a module goes on, Parison names the modules that go on with it and why, and the "
                            + "documents it creates, in the folder you pick. Afterwards it links every one of them.")
                    .text("de", "Bevor ein Modul angeht, nennt Parison die Module, die mit angehen, und warum, und die "
                            + "Dokumente, die dabei entstehen, im Ordner deiner Wahl. Danach verlinkt es jedes davon.")
                    .text("ja", "モジュールをオンにする前に、一緒にオンになるモジュールとその理由、選んだフォルダーに作成"
                            + "されるドキュメントを示します。オンにした後は、そのすべてへのリンクを表示します。")
                    .forEveryone()
                .and()
                .feature(ChangeKind.NEW, "server-modules")
                    .title("What an update changed")
                    .title("de", "Was ein Update geändert hat")
                    .title("ja", "更新で変わったこと")
                    .in("server")
                    .text("Server, Modules shows what an update changed, what needs your action and which documents "
                            + "were converted to a newer data version.")
                    .text("de", "Server, Module zeigt, was ein Update geändert hat, was du tun musst und welche "
                            + "Dokumente in eine neuere Datenversion umgewandelt wurden.")
                    .text("ja", "「サーバー」の「モジュール」には、更新で変わったこと、対応が必要なこと、新しいデータ"
                            + "バージョンに変換された文書が表示されます。")
                    .screenshot("server-modules")
                    .forAdministrators()
                    .opens(ParisonPlace.SERVER_MODULES)
                .and()
                .feature(ChangeKind.NEW, "folders")
                    .title("Folders and a trash")
                    .title("de", "Ordner und ein Papierkorb")
                    .title("ja", "フォルダーとごみ箱")
                    .in("projects")
                    .text("Documents and files of every kind share one folder tree. The trash keeps what you delete "
                            + "for a day, and a restored item takes a number if its name is in use.")
                    .text("de", "Dokumente und Dateien jeder Art teilen sich einen Ordnerbaum. Der Papierkorb behält "
                            + "Gelöschtes einen Tag, und Wiederhergestelltes bekommt eine Nummer, wenn sein Name "
                            + "vergeben ist.")
                    .text("ja", "あらゆる種類のドキュメントとファイルが1つのフォルダーツリーに並びます。ごみ箱は削除した"
                            + "ものを1日保持し、復元したものの名前が使われていれば番号が付きます。")
                    .forEveryone()
                .and()
                .feature(ChangeKind.NEW, "together")
                    .title("Working together, live")
                    .title("de", "Gemeinsam arbeiten, live")
                    .title("ja", "ライブで一緒に作業")
                    .in("projects")
                    .text("See who else is in a document and every change as it happens. Comment with replies and "
                            + "images, look back through the history, and undo, even after reloading the page.")
                    .text("de", "Sieh, wer noch in einem Dokument ist, und jede Änderung, während sie passiert. "
                            + "Kommentiere mit Antworten und Bildern, sieh in den Verlauf und mach rückgängig, auch "
                            + "nach dem Neuladen.")
                    .text("ja", "ドキュメントに誰がいるか、すべての変更をその場で確認できます。返信や画像付きでコメントし、"
                            + "履歴をさかのぼり、ページを再読み込みした後でも元に戻せます。")
                    .forEveryone()
                .and()
                .feature(ChangeKind.NEW, "every-word")
                    .title("Every word kept")
                    .title("de", "Jedes Wort bleibt")
                    .title("ja", "すべての言葉を守る")
                    .in("projects")
                    .text("When your changes meet someone else's, Parison shows where and lets you keep yours. "
                            + "After a crash, it offers the changes your browser still holds.")
                    .text("de", "Treffen deine Änderungen auf die eines anderen, zeigt Parison, wo, und lässt dich "
                            + "deine behalten. Nach einem Absturz bietet es an, was dein Browser noch hat.")
                    .text("ja", "自分の変更が他の人の変更とぶつかると、Parison はその場所を示し、自分の変更を残せます。"
                            + "クラッシュの後は、ブラウザーに残っている変更を提案します。")
                    .forEveryone()
                .and()
                .feature(ChangeKind.NEW, "agents")
                    .title("AI agents with your rights, never more")
                    .title("de", "KI-Agenten mit deinen Rechten, nie mehr")
                    .title("ja", "あなたの権限を超えない AI エージェント")
                    .in("agents")
                    .text("Connect an agent through MCP. It works in one of four modes, from storing every change to "
                            + "suggesting everything, and you can undo its work or revoke it.")
                    .text("de", "Verbinde einen Agenten über MCP. Er arbeitet in einem von vier Modi, vom Speichern "
                            + "jeder Änderung bis zum Vorschlagen von allem, und du kannst seine Arbeit rückgängig "
                            + "machen oder ihn sperren.")
                    .text("ja", "MCP でエージェントを接続できます。すべての変更を保存するものからすべてを提案するものまで"
                            + "4つのモードで動き、作業を元に戻したり、接続を取り消したりできます。")
                    .forEveryone()
                    .opens(ParisonPlace.ACCOUNT)
                .and()
                .entry(ChangeKind.NEW, "agent-sign-in")
                    .title("Signing an agent in")
                    .title("de", "Einen Agenten anmelden")
                    .title("ja", "エージェントのサインイン")
                    .in("agents")
                    .text("An agent signs in through your browser, or a script uses a connection key you create.")
                    .text("de", "Ein Agent meldet sich über deinen Browser an, oder ein Skript nutzt einen "
                            + "Verbindungsschlüssel, den du erstellst.")
                    .text("ja", "エージェントはブラウザーからサインインし、スクリプトは自分で作成した接続キーを使います。")
                    .forEveryone()
                .and()
                .entry(ChangeKind.NEW, "agent-strict")
                    .title("Stricter agents for a project")
                    .title("de", "Strengere Agenten für ein Projekt")
                    .title("ja", "プロジェクトごとに厳しく")
                    .in("agents")
                    .text("A project's owner can make agents stricter for that project. Suggestions wait for a "
                            + "person to accept or reject them.")
                    .text("de", "Der Besitzer eines Projekts kann Agenten für dieses Projekt strenger machen. "
                            + "Vorschläge warten, bis jemand sie annimmt oder ablehnt.")
                    .text("ja", "プロジェクトのオーナーは、そのプロジェクトでエージェントをより厳しくできます。提案は、"
                            + "誰かが承認か却下するまで待ちます。")
                    .forEveryone()
                .and()
                .entry(ChangeKind.NEW, "agent-named")
                    .title("The agent behind a change")
                    .title("de", "Der Agent hinter einer Änderung")
                    .title("ja", "変更をしたエージェント")
                    .in("agents")
                    .text("A document's summary names the agent behind its latest change, along with the person it "
                            + "works for.")
                    .text("de", "Die Zusammenfassung eines Dokuments nennt den Agenten hinter seiner letzten "
                            + "Änderung, zusammen mit der Person, für die er arbeitet.")
                    .text("ja", "ドキュメントの概要には、最新の変更をしたエージェントと、その依頼者が表示されます。")
                    .forEveryone()
                .and()
                .entry(ChangeKind.NEW, "archives")
                    .title("Project archives")
                    .title("de", "Projektarchive")
                    .title("ja", "プロジェクトのアーカイブ")
                    .in("projects")
                    .text("Export a project as one ZIP archive and import it as a new project on any Parison server, "
                            + "with its folders, their access and the file revisions documents pin.")
                    .text("de", "Exportiere ein Projekt als ZIP-Archiv und importiere es als neues Projekt auf jedem "
                            + "Parison-Server, mit seinen Ordnern, deren Zugriff und den Dateirevisionen, die "
                            + "Dokumente anheften.")
                    .text("ja", "プロジェクトを1つの ZIP アーカイブとして書き出し、どの Parison サーバーにも新しい"
                            + "プロジェクトとして読み込めます。フォルダー、そのアクセス権、ドキュメントが固定して"
                            + "いるファイルのリビジョンも含まれます。")
                    .forEveryone()
                    .opens(ParisonPlace.PROJECT_EXPORT);
    }
}
