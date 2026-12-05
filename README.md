# Freiraum für Android

Eine eigenständige Android-App mit deutscher Videosuche und direkter Wiedergabe über NewPipe Extractor. Mit optionaler Google-Verknüpfung für Abos und eigene Playlists sowie Hintergrundwiedergabe. Keine eigenen Werbeeinblendungen, keine Analyse-SDKs und kein zwischengeschalteter Video-Server.

Repository: [forsti94/Freiraum](https://github.com/forsti94/Freiraum). Die APK und das Quellcode-Auslieferungsarchiv werden beim lokalen Bau im Ordner `output/` erzeugt; generierte Dateien und private Signaturschlüssel werden nicht im Repository gespeichert.

## Installieren

1. `output/Freiraum-1.1.1.apk` auf dein Android-Handy übertragen und öffnen. Bei gleicher App-Signatur kann Version 1.0 direkt aktualisiert werden.
2. Die Datei dort öffnen und dem verwendeten Browser oder Dateimanager bei Bedarf „Unbekannte Apps installieren“ erlauben.
3. „Installieren“ wählen und Freiraum starten.

Benötigt Android 8.0 oder neuer und eine Internetverbindung. Die APK ist mit einem lokalen Entwicklungsschlüssel signiert. Es ist kein Play-Store-Paket. Den privaten Schlüssel aus `.signing/` aufbewahren, falls spätere Versionen als Update derselben Installation gebaut werden sollen; er wird nicht im Quellcode-Archiv verteilt.

## Funktionen

- YouTube-Videos suchen, Vorschaubilder und Kanalnamen anzeigen.
- Weitere Suchergebnisse laden.
- Videos mit Ton im integrierten Media3-Player ansehen.
- Qualität wählen, im Video springen und Vollbild einschalten.
- YouTube-, Shorts- und Live-Links einfügen oder über „Teilen“ an Freiraum senden.
- Ton läuft beim Verlassen der App und bei gesperrtem Bildschirm weiter. Pause/Fortsetzen und Springen über die Android-Mediensteuerung; Rückkehr zur Wiedergabe über die Benachrichtigung.
- Ein eigener MediaSessionService mit Audiofokus und Wake-Lock hält die Wiedergabe unabhängig von der Oberfläche aktiv. Kopfhörer-Trennung pausiert die Wiedergabe. „Wiedergabe beenden“ stoppt sie ausdrücklich.
- Optionales Google-Konto: Abos und eigene Playlists mit reinem Lesezugriff laden, durchblättern und deren öffentliche Videos abspielen. Die Google-Einrichtung ist vor der ersten Anmeldung erforderlich: siehe [GOOGLE-SETUP.md](GOOGLE-SETUP.md).
- **Abo-Feed (Prototyp):** Öffne im YouTube-Konto **Neueste Videos aus deinen Abos**. Freiraum zeigt bis zu 100 öffentliche Videos aus deinen abonnierten Kanälen, neueste zuerst, mit Vorschaubild, Kanal und Veröffentlichungsdatum. Antippen öffnet den Freiraum-Player. Die bisherigen Listen **Meine Abos** und **Meine Playlists** bleiben erhalten.

## Abo-Feed ausprobieren

1. Google-Konto wie bisher verknüpfen. Der Feed nutzt denselben YouTube-Lesezugriff und braucht keine zusätzlichen OAuth-Berechtigungen.
2. **Neueste Videos aus deinen Abos** öffnen, Karten durchscrollen und ein Video antippen.
3. **Aktualisieren** lädt neu. Beim Wiederöffnen derselben Kontoseite wird ein erfolgreicher Feed für fünf Minuten nur im Arbeitsspeicher aufbewahrt. Fehler einzelner Kanäle werden angezeigt, ohne andere Videos auszublenden.
4. Zum Einstieg holt der Feed bis zu zehn aktuelle Uploads je Kanal. Bei vielen Abos kann das erstmalige Laden länger dauern; es ist kein Nachbau des vollständigen YouTube-Algorithmus. Kontodaten und Vorschaubilder gehen nur direkt an Google/YouTube, mit getrennten Netzwerk-Clients.

Eine parallel installierbare Debug-Vorschau lässt sich mit Gradle über `assembleDebug -PfeedPreview` bauen (Android-SDK und Entwicklungsschlüssel wie unten einrichten). Diese verwendet den eigenen Paketnamen `at.freiraum.video.feedpreview` und benötigt für Google einen zusätzlichen Android-OAuth-Client mit diesem Paketnamen und dem SHA-1 ihrer APK-Signatur. Der bestehende Client und die normale Installation bleiben unverändert. Siehe [Google-Anleitung für den Abo-Feed](GOOGLE-CLIENT-ABO-FEED.md).

## Grenzen und Datenschutz

„Beliebige Videos“ bedeutet hier öffentlich zugängliche, technisch abrufbare Videos. Private, kostenpflichtige, regional gesperrte oder altersbeschränkte Inhalte können nicht zugesichert werden. Die optionale Google-Verknüpfung gibt Lesezugriff auf Kontolisten; sie authentifiziert nicht den separaten NewPipe-Videoabruf. YouTube kann Zugriffe blockieren oder seine Schnittstellen ändern. Dann kann ein Update der Extractor-Bibliothek nötig werden. Eine dauerhaft funktionierende werbefreie Wiedergabe wird nicht garantiert. Sponsoring, das Bestandteil eines Videos ist, bleibt erhalten.

Suchanfragen, Videoabrufe und Vorschaubilder gehen direkt an YouTube/Google. Dabei wird unter anderem die IP-Adresse übertragen. Die App speichert keinen dauerhaften Suchverlauf. Für Hintergrundwiedergabe verwendet sie zusätzlich die Android-Berechtigungen für einen Medien-Vordergrunddienst und Wake-Locks. Die Medienbenachrichtigung bleibt während der Wiedergabe sichtbar. Es gibt keine Download-Funktion.

Google Play-Dienste werden ausschließlich für die optionale Kontofreigabe verwendet. Zugriffstokens bleiben im Arbeitsspeicher und werden nicht an Video-CDNs übermittelt. Nur Verknüpfungsstatus und Kanal-Anzeigename werden lokal gespeichert. Die Kontoverknüpfung kann in der App widerrufen werden. Weitere Angaben und die Einrichtung des Google-Cloud-Projekts stehen in [GOOGLE-SETUP.md](GOOGLE-SETUP.md).

## Selbst bauen (Windows)

```powershell
.\bootstrap.ps1
.\build.ps1
```

`bootstrap.ps1` lädt Temurin JDK 17, Gradle 8.13 und das Android-SDK ausschließlich in `.tools/` und akzeptiert die zum Bau benötigten Android-SDK-Lizenzen. `build.ps1` erzeugt einen lokalen Entwicklungsschlüssel, baut die APK, führt Unit-Tests und Android Lint aus und prüft die APK-Signatur. Für einen zusätzlichen echten Netzwerk-Test von Suche, Folgeseite, Stream-Extraktion und Medienabruf:

```powershell
.\build.ps1 -Verify
```

Die App lässt sich alternativ als Gradle-Projekt in Android Studio öffnen. Nach `bootstrap.ps1` und `build.ps1` sind die lokale SDK-Konfiguration und Signaturdatei angelegt. Der Live-Test kann an YouTube-Sicherheitsprüfungen oder Netzwerksperren scheitern und ersetzt keinen Test auf einem Android-Gerät.

## Prüfstand

Version 1.1 wurde mit APK-Bau, sieben Unit-Tests, Android Lint (keine Fehler), APK-Signatur sowie Live-Abruf von Suche, Folgeseite, Stream-Informationen und einem tatsächlichen HLS-Videosegment geprüft. Google-Anmeldung und Sperrbildschirmwiedergabe benötigen zusätzlich Tests auf einem Android-Gerät; ohne registriertes Cloud-Projekt ist kein vollständiger Google-Kontotest möglich. Live-Tests sind Momentaufnahmen und können später durch Änderungen oder Sperren bei YouTube anders ausfallen.

## Lizenz und Abhängigkeiten

Freiraum steht unter GPL-3.0-or-later; siehe `LICENSE`. Keine offizielle App von Google, YouTube oder Team NewPipe.

- [NewPipe Extractor v0.27.1](https://github.com/TeamNewPipe/NewPipeExtractor/tree/v0.27.1), GPL-3.0-or-later.
- [AndroidX Media3 1.5.1](https://github.com/androidx/media/tree/1.5.1), Apache-2.0.
- [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview), Apache-2.0.
- [OkHttp 4.12.0](https://github.com/square/okhttp/tree/parent-4.12.0), Apache-2.0.
- [Google Play services Auth 21.5.0](https://developers.google.com/android/guides/overview), unter Googles jeweiligen SDK-Bedingungen.
- Weitere transitiv verwendete Bibliotheken werden von Gradle aufgelöst. Ihre Versionsangaben und Quellarchive liegen im Auslieferungsarchiv unter `dependency-sources/`.

Der zugehörige App-Quellcode mit Bauanleitung und verfügbaren Abhängigkeitsquellen wird als `output/Freiraum-1.1.1-Quellcode.zip` mitgeliefert. Die komplette unveränderte NewPipe-Extractor-Quelle liegt zusätzlich unter `upstream-sources/` im Quellcode-Archiv.
