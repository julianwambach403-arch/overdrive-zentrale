# overdrive-zentrale
Web-App zum Fahren von Anki-Overdrive-Autos per Bluetooth. Alles steckt in `index.html`.

- iPhone: im Browser „Bluefy“ öffnen (Safari kann kein Bluetooth)
- Android, Windows, Mac: Chrome oder Edge
- Ohne Autos: „Mit Testautos ausprobieren“

Bisher nur mit simulierten Autos getestet. Kein offizielles Anki-Produkt.

## Gemeinsam fahren

Ein Gerät öffnet unter „Freunde“ einen Raum und verbindet alle Autos, die anderen treten mit Raumcode oder QR-Code bei. Mit „Nur hosten“ fährt das Host-Gerät nicht mit. Die Verbindung läuft über WebRTC, vermittelt vom öffentlichen Server von PeerJS. Lizenzen der Bibliotheken stehen in `lib/LIZENZEN.txt`.

## Sounds

Die Effekte in `snd/` wurden mit ElevenLabs erzeugt. Fehlt eine Datei, spielt die App einen einfachen Ton.
