# Lecteur PDF (SV)

Lecteur PDF Android simple, sans pub ni Internet, qui peut être choisi comme **appli par défaut** pour les PDF.

- Défilement vertical, zoom au pincement et double-tap
- Reprise à la dernière page lue, fichiers récents
- Mode nuit, aller à une page, partager
- Tap sur la page = plein écran

## Compiler
Chaque push sur `main` compile l'APK via GitHub Actions et le publie dans **Releases**.
Pour une mise à jour : augmenter `versionCode` (+1) et `versionName` dans `app/build.gradle.kts`.

## Limites (v1)
Moteur PdfRenderer d'Android : pas de recherche ni de sélection de texte, pas de PDF protégés par mot de passe.
