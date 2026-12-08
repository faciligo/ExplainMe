# ExplainMe

> Comprendre un mot en langage simple, sans internet et sans rien envoyer.

<img src="store/icone-512.png" width="96" alt="Icône ExplainMe">

ExplainMe est une appli Android. Vous sélectionnez un mot dans n'importe quelle appli, puis vous choisissez **ExplainMe** dans le menu du texte. Une explication simple s'affiche dans un panneau. L'IA tourne **sur le téléphone** : rien ne part sur internet. Les mots expliqués sont gardés pour être révisés plus tard sous forme de quiz.

<img src="store/capture-accueil.jpg" width="300" alt="Écran d'accueil d'ExplainMe">

## Fonctionnalités

- Explication d'un mot depuis le menu de sélection de texte d'Android (`PROCESS_TEXT`).
- Modèle de langage local, téléchargé une seule fois et choisi selon la mémoire du téléphone.
- Révision des mots appris : quiz à 3 choix.
- 15 explications offertes, puis un achat unique (Google Play Billing). Aucune publicité.

## Comment l'appli a été construite

- **Langage** : Kotlin, vues XML, Room pour le cache des mots, coroutines.
- **IA sur l'appareil** : [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) avec des modèles sous licence Apache 2.0 (Gemma, Qwen3), exécutés sur le GPU ou le CPU.
- **Développement assisté par IA** : le code a été écrit avec [Claude Code](https://claude.com/claude-code).
- **Ce qui a marché** : l'intégration au menu du texte d'Android, et le cache qui rend instantané un mot déjà expliqué.
- **Ce qui a été plus difficile** :
  - la taille des modèles et le temps de réponse sur les téléphones modestes ;
  - Qwen3 « réfléchit » longtemps avant de répondre ; il faut couper cette réflexion dans le prompt ;
  - certains fichiers de modèle ne fonctionnent que sur GPU.

## Lancer le projet

Pas besoin d'Android Studio : la compilation se fait dans Docker.

```powershell
.\build.ps1          # APK de debug dans .\out\
.\build.ps1 test     # tests unitaires
```

La version de publication (`.\build.ps1 bundleRelease`) demande une clé de signature (`keystore.properties`), qui n'est pas incluse dans ce dépôt.

## Licence

[MIT](LICENSE)
