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

package de.splatgames.parison.server.platform.mail.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes the emails Parison sends, in English, German or Japanese.
 *
 * <p>Each email says who sent it and why, what the link does and until when, and what to do if it was not expected.
 * Times are written in the email's language and in UTC, with the zone named, because the server does not know the
 * reader's time zone. A language other than {@code de} or {@code ja} gets English.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Mailer
 */
public final class MailTexts {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private MailTexts() {
    }

    /**
     * Writes an invitation.
     *
     * @param language  the language of the email, a BCP 47 tag such as {@code de}, or {@code null} for English
     * @param to        the newcomer's address
     * @param inviter   the display name of who invited them, or {@code null} if the invitation came from the host
     * @param name      the newcomer's display name
     * @param url       the invitation link
     * @param expiresAt when the link stops working
     * @return the email
     */
    @NotNull
    public static MailMessage invitation(@Nullable final String language,
                                         @NotNull final String to,
                                         @Nullable final String inviter,
                                         @NotNull final String name,
                                         @NotNull final String url,
                                         @NotNull final Instant expiresAt) {
        final Locale locale = locale(language);
        final String until = time(expiresAt, locale);
        return switch (locale.getLanguage()) {
            case "de" -> new MailMessage(to, inviter == null ? "Deine Einladung zu Parison"
                    : inviter + " hat dich zu Parison eingeladen",
                    "Hallo " + name + ",\n\n"
                    + (inviter == null ? "für dich wurde ein Konto in Parison angelegt."
                    : inviter + " hat dich eingeladen, in Parison mitzuarbeiten.")
                    + " Öffne diesen Link und wähle, wie du dich anmeldest:\n\n" + url + "\n\n"
                    + "Der Link funktioniert einmal und bis " + until + ". Danach kann dir "
                    + (inviter == null ? "der Administrator" : inviter) + " einen neuen schicken.\n\n"
                    + "Wenn du diese Einladung nicht erwartet hast, kannst du diese E-Mail ignorieren.\n");
            case "ja" -> new MailMessage(to, inviter == null ? "Parison への招待" : inviter + " さんから Parison への招待",
                    name + " さん\n\n"
                    + (inviter == null ? "Parison にアカウントが作成されました。"
                    : inviter + " さんから Parison での共同作業に招待されました。")
                    + "次のリンクを開いて、サインイン方法を選んでください。\n\n" + url + "\n\n"
                    + "このリンクは一度だけ、" + until + " まで使えます。期限が過ぎたら、"
                    + (inviter == null ? "管理者" : inviter + " さん") + "に新しいリンクを頼んでください。\n\n"
                    + "心当たりがない場合は、このメールを無視してください。\n");
            default -> new MailMessage(to, inviter == null ? "Your invitation to Parison"
                    : inviter + " invited you to Parison",
                    "Hello " + name + ",\n\n"
                    + (inviter == null ? "an account in Parison was created for you."
                    : inviter + " invited you to work with them in Parison.")
                    + " Open this link and choose how you sign in:\n\n" + url + "\n\n"
                    + "The link works once, until " + until + ". After that, "
                    + (inviter == null ? "an administrator" : inviter) + " can send you a new one.\n\n"
                    + "If you did not expect this invitation, you can ignore this email.\n");
        };
    }

    /**
     * Writes a password reset email.
     *
     * @param language  the language of the email, a BCP 47 tag, or {@code null} for English
     * @param to        the person's address
     * @param name      the person's display name
     * @param creator   the display name of the administrator who created the link, or {@code null} if the person
     *                  asked for it on the sign-in page
     * @param url       the reset link
     * @param expiresAt when the link stops working
     * @return the email
     */
    @NotNull
    public static MailMessage reset(@Nullable final String language,
                                    @NotNull final String to,
                                    @NotNull final String name,
                                    @Nullable final String creator,
                                    @NotNull final String url,
                                    @NotNull final Instant expiresAt) {
        final Locale locale = locale(language);
        final String until = time(expiresAt, locale);
        return switch (locale.getLanguage()) {
            case "de" -> new MailMessage(to, "Neues Passwort für Parison",
                    "Hallo " + name + ",\n\n"
                    + (creator == null
                    ? "jemand hat auf der Anmeldeseite einen Link für ein neues Passwort angefordert."
                    : creator + " hat dir einen Link für ein neues Passwort erstellt.")
                    + " Öffne ihn, um ein neues Passwort zu wählen:\n\n" + url + "\n\n"
                    + "Der Link funktioniert einmal und bis " + until + ". Wenn du ihn benutzt, werden alle deine "
                    + "Sitzungen beendet; ein zweiter Faktor bleibt bestehen.\n\n"
                    + "Wenn du das nicht warst, ignoriere diese E-Mail: dein Passwort bleibt, wie es ist.\n");
            case "ja" -> new MailMessage(to, "Parison のパスワード再設定",
                    name + " さん\n\n"
                    + (creator == null ? "サインインページからパスワード再設定のリンクが求められました。"
                    : creator + " さんがパスワード再設定のリンクを作成しました。")
                    + "次のリンクを開いて、新しいパスワードを決めてください。\n\n" + url + "\n\n"
                    + "このリンクは一度だけ、" + until + " まで使えます。使うと、すべてのセッションが終了します。"
                    + "2 段階認証はそのまま残ります。\n\n"
                    + "心当たりがない場合は、このメールを無視してください。パスワードは変わりません。\n");
            default -> new MailMessage(to, "Choose a new password for Parison",
                    "Hello " + name + ",\n\n"
                    + (creator == null ? "somebody asked for a new password on the sign-in page."
                    : creator + " created a link for you to choose a new password.")
                    + " Open it to choose one:\n\n" + url + "\n\n"
                    + "The link works once, until " + until + ". Using it ends all your sessions; a second factor "
                    + "stays as it is.\n\n"
                    + "If this was not you, ignore this email: your password stays as it is.\n");
        };
    }

    /**
     * Writes the notice to a project's owner that a member's access ends soon.
     *
     * @param to          the owner's address
     * @param owner       the owner's display name
     * @param member      the member's display name
     * @param project     the project's name
     * @param accessUntil the member's last day, inclusive
     * @param membersUrl  the link to the project's members, or {@code null} if the server has no public address
     * @return the email, in English: the notice is sent outside any request, where nobody's language is known
     */
    @NotNull
    public static MailMessage accessEnding(@NotNull final String to,
                                           @NotNull final String owner,
                                           @NotNull final String member,
                                           @NotNull final String project,
                                           @NotNull final LocalDate accessUntil,
                                           @Nullable final String membersUrl) {
        final String day = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.ENGLISH)
                .format(accessUntil);
        return new MailMessage(to, member + "'s access to " + project + " ends on " + day,
                "Hello " + owner + ",\n\n"
                + member + " has access to " + project + " until the end of " + day + " (UTC). After that, Parison "
                + "removes them from the project; what they changed stays, with their name on it.\n\n"
                + (membersUrl == null ? "To keep them longer, change the date in the project's members."
                : "To keep them longer, change the date in the project's members:\n\n" + membersUrl) + "\n");
    }

    /**
     * Writes the test email of the email server settings.
     *
     * @param to     the address
     * @param name   the display name of the administrator who asked for it
     * @param server the server's public address, or {@code null} if it has none
     * @return the email, in English, like the server settings it tests
     */
    @NotNull
    public static MailMessage test(@NotNull final String to,
                                   @NotNull final String name,
                                   @Nullable final String server) {
        return new MailMessage(to, "Parison can send email",
                "Hello " + name + ",\n\n"
                + "this is the test email you asked for" + (server == null ? "" : " on " + server) + ". Invitations "
                + "and reset links can now be emailed as well as copied.\n");
    }

    /**
     * Returns the locale of an email's language.
     *
     * @param language a BCP 47 tag, or {@code null}
     * @return German, Japanese or English
     */
    @NotNull
    static Locale locale(@Nullable final String language) {
        if (language == null) {
            return Locale.ENGLISH;
        }
        final String primary = Locale.forLanguageTag(language.strip()).getLanguage();
        return switch (primary) {
            case "de" -> Locale.GERMAN;
            case "ja" -> Locale.JAPANESE;
            default -> Locale.ENGLISH;
        };
    }

    /**
     * Writes a time in a language, in UTC, with the zone named.
     *
     * @param time   the time
     * @param locale the language
     * @return the time, such as {@code December 4, 2026, 2:00 PM UTC}
     */
    @NotNull
    private static String time(@NotNull final Instant time, @NotNull final Locale locale) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(locale)
                .withZone(ZoneOffset.UTC).format(time) + " UTC";
    }
}
