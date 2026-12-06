# Vereinsregatta

Android-App (Kotlin, Jetpack Compose, Room) zur Zeitnahme und Auswertung von Vereinsregatten
nach Yardstick (Low-Point-System) und der Vereinsmeisterschaft. Offline, ein Gerät schreibt.

- Fachliche Festlegungen, Aufbau und Verlauf: [PROJEKT.md](PROJEKT.md)
- Bau: GitHub Actions (`.github/workflows/build.yml`) führt die Tests aus und baut bei jedem
  Push auf `main` eine signierte APK. Download unter *Actions* > letzter Lauf > *Artifacts*.
- Startwerte der Bootsklassen: DSV-Yardstickzahlen 2025. Die Liste wird in der App je Jahr gepflegt.

## Lizenz

Copyright (C) 2026 paeppi88

Dieses Programm ist freie Software: Sie können es unter den Bedingungen der GNU General Public
License, Version 3, wie von der Free Software Foundation veröffentlicht, weitergeben und/oder
verändern. Es wird in der Hoffnung verbreitet, dass es nützlich ist, aber OHNE JEDE GEWÄHR.
Details siehe [LICENSE](LICENSE) (GPL-3.0).
