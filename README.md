# Vereinsregatta

Android-App (Kotlin, Jetpack Compose, Room) zur Zeitnahme und Auswertung von Vereinsregatten
nach Yardstick (Low-Point-System) und der Vereinsmeisterschaft. Offline, ein Gerät schreibt.

- Fachliche Festlegungen, Aufbau und Verlauf: [PROJEKT.md](PROJEKT.md)
- Bau: GitHub Actions (`.github/workflows/build.yml`) führt die Tests aus und baut bei jedem
  Push auf `main` eine signierte APK. Download unter *Actions* > letzter Lauf > *Artifacts*.
- Startwerte der Bootsklassen: DSV-Yardstickzahlen 2025. Die Liste wird in der App je Jahr gepflegt.
