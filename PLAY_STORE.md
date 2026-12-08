# Publication d'ExplainMe sur le Play Store

État au 22 septembre 2026. Ce qui est **fait** est dans le code ; ce qui est **à faire**
demande une action de ta part, parce que cela suppose un compte ou une décision.

**Modèle économique retenu** : application gratuite au téléchargement, **15 explications
offertes**, puis un **achat unique à 2,99 €**. Aucune publicité.

---

## 1. Ce qui est en place

- **Clé d'envoi** créée : `keystore/explainme-upload.jks`, RSA 4096, valable 30 ans.
  Mot de passe aléatoire dans `keystore.properties`.
  Empreinte SHA-256 : `0D:24:EB:28:FC:14:1A:07:A5:9B:74:C9:D1:CB:1C:7E:AE:2E:CD:44:73:9E:2F:00:F2:E9:83:27:28:F1:20:E3`
  **Ces deux fichiers sont exclus du dépôt. Sauvegarde-les ailleurs : sans eux, plus aucune
  mise à jour de l'application n'est possible, jamais.**
- **Achat unique** via Google Play Billing 9.1 : identifiant de produit `explainme_complet`,
  type « produit non consommable ». Le prix affiché vient de Google Play, il n'est pas
  écrit dans l'application.
- **Essai** de 15 explications, compté dans le téléphone. Les mots déjà expliqués se
  revoient librement et la révision reste gratuite : seules les explications réellement
  calculées sont décomptées, et une explication ratée ne coûte rien.
- **Droit d'accès rétabli automatiquement** après une réinstallation ou sur un autre
  téléphone, car c'est Google Play qui en est la référence.
- **Aucune publicité** : ni AdMob, ni SDK de consentement, ni identifiant publicitaire.
  Permissions restantes : `INTERNET` et `BILLING`.
- **Politique de confidentialité** rédigée : `CONFIDENTIALITE.md`.

## 2. À faire, dans l'ordre

### a. Compte développeur Play
Inscription unique, 25 $ US, avec vérification d'identité — compter quelques jours.
Depuis 2023, un compte **personnel** doit faire tester l'application par **12 personnes
pendant 14 jours** avant d'accéder à la production. **C'est le délai le plus long de tout
le processus : à lancer en premier.**

### b. Profil de paiement marchand
Obligatoire pour vendre quoi que ce soit. À créer dans la Play Console, section Paiements.
Sans lui, le produit ne peut pas être activé.

### c. Créer le produit
Play Console → *Monétiser → Produits → Produits intégrés à l'application* :
- Identifiant : `explainme_complet` — **il doit correspondre exactement à la constante
  `Achat.PRODUIT` du code.**
- Nom : « Version complète »
- Description : « Débloque toutes les explications, pour toujours. Un seul paiement. »
- Prix : **2,99 €**
- État : **actif**

### d. Héberger la politique de confidentialité
Le Play Store exige une **URL publique**. Page HTML prête : `confidentialite.html` (à déposer sous les noms
`index.html` et `confidentialite.html` dans un dépôt GitHub public, puis activer GitHub Pages, comme pour DecodeMe).
Ancienne suggestion, pour mémoire : dépôt
public et GitLab Pages. Convertir `CONFIDENTIALITE.md` en page HTML et noter l'adresse.

### e. Construire le bundle
    .\build.ps1 bundleRelease
Produit `out/ExplainMe-release.aab`. Le Play Store n'accepte plus les APK.
**Déjà fait : `out/ExplainMe-0.37-release.aab`** (versionCode 37, niveau d'API 36 exigé par la console,
signé avec la clé d'envoi : empreinte SHA-256 identique à celle du §1).

### f. Tester l'achat
**La facturation ne fonctionne pas hors du Play Store.** Il faut :
1. Envoyer le bundle sur la piste de **test interne**.
2. Ajouter ton compte Google dans *Configuration → Tests de licence*, ce qui permet
   d'acheter sans être débité.
3. Installer l'application **depuis le Play Store**, pas par copie de fichier.

À vérifier dans cet ordre : le prix s'affiche bien dans les réglages ; l'achat aboutit ;
le déblocage est immédiat ; après désinstallation et réinstallation, le droit d'accès
revient seul.

### g. Formulaire « Sécurité des données »
- Collecte de données : **non**.
- Partage : **non**.
- Identifiant publicitaire : **non** (il n'y a plus de publicité).
- Chiffrement en transit : sans objet côté ExplainMe ; le téléchargement du modèle et les
  échanges avec Google Play passent par HTTPS.
- Suppression des données : possible dans l'application.

### h. Public cible et classification
**Grand public, 13 ans et plus**, avec un mode enfant utilisé sous la responsabilité d'un
adulte. Ne pas s'inscrire au programme « Familles ». Aucun contenu violent, sexuel ni jeu
d'argent ; l'application ne contient **pas** de publicité, ce qui simplifie le
questionnaire.

### i. Fiche du magasin
- Icône **512 × 512** : prête, `store/icone-512.png` (nouvelle icône du 29/09/2026).
- Bandeau **1024 × 500**.
- Deux captures d'écran minimum par format de téléphone.

---

## 3. Textes proposés pour la fiche

**Nom** (30 caractères maximum)

    ExplainMe

**Description courte** (80 caractères maximum)

    Comprendre un mot en langage simple, sans internet et sans rien envoyer.

**Description complète**

    ExplainMe explique n'importe quel mot en langage simple, accessible dès 8 ans.

    Sélectionnez une phrase dans votre navigateur, choisissez le mot qui vous arrête, et
    l'explication arrive avec un exemple. Donnez la phrase entière plutôt que le mot seul :
    un mot a souvent plusieurs sens, et c'est la phrase qui indique lequel vous cherchez.

    TOUT SE PASSE SUR VOTRE TÉLÉPHONE
    L'intelligence artificielle tourne en local. Ce que vous écrivez ne part sur aucun
    serveur, et l'application fonctionne sans connexion. Un téléchargement unique d'environ
    2 Go installe le modèle. Aucune publicité, aucun traceur, aucun compte à créer.

    POUR LES ADULTES COMME POUR LES ENFANTS
    L'explication reste toujours simple ; seul l'exemple change, pris dans le quotidien
    d'un adulte ou dans celui d'un enfant, selon le profil choisi.

    RÉVISER POUR RETENIR
    Les mots expliqués sont conservés. Un quiz vous les repropose à intervalles croissants,
    avec un suivi de votre série de bonnes réponses.

    ESSAYEZ AVANT D'ACHETER
    Les 15 premières explications sont offertes. Ensuite, un paiement unique de 2,99 €
    débloque l'application pour toujours — pas d'abonnement.

    Français et anglais, lecture à voix haute.

---

## 4. Points de vigilance

- **Poids** : environ 30 Mo de bundle, puis 2 Go de modèle au premier lancement. À annoncer
  dans la description, sous peine de mauvaises notes.
- **Lenteur** : 8 à 12 secondes pour charger le modèle, puis 7 à 9 secondes par explication
  sur un téléphone milieu de gamme. C'est le prix du traitement local — autant l'assumer
  dans la description plutôt que de décevoir.
- **Compteur d'essai remis à zéro** si l'utilisateur efface les données de l'application.
  Accepté : seul l'achat a besoin d'être infalsifiable, et il vient de Google Play.
- **Minification** laissée désactivée : le poids vient des bibliothèques natives, que la
  minification ne réduit pas, et elle risquerait de casser les appels JNI de LiteRT-LM.
- **Licence Gemma** : Gemma 4 est sous Apache 2.0, donc sans obligation d'affichage. La
  mention dans *À propos* reste une bonne pratique.
