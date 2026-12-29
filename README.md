# Quiz TV — Android TV

Application Android TV (Kotlin, WebView plein ecran) qui lance directement
le jeu Quiz TV heberge sur GitHub Pages :

https://mathieujallois-oss.github.io/Quiz-TV/

Les joueurs rejoignent la partie depuis leur telephone en scannant le QR code
affiche sur la television. Aucune installation sur les telephones.

- Version 1.3.1, package `com.quiztv.tv`, signature stable.
- Ecran d'accueil Android TV (LEANBACK_LAUNCHER) + lanceur classique.
- Telecommande : fleches pour naviguer, OK pour valider, Retour deux fois
  pour quitter, touche Menu pour recharger la page.
- Ecran garde allume pendant la partie, plein ecran paysage.

## Mises a jour automatiques

Deux niveaux, a ne pas confondre :

1. **Le jeu** (questions, ecrans, musique, regles) vit sur GitHub Pages,
   depot `Quiz-TV`. Chaque push sur ce depot est en ligne apres le
   deploiement Pages (environ 1 a 2 minutes), et l'application charge
   toujours la derniere version au lancement, sans cache : rien a
   reinstaller, jamais.
2. **L'APK tele** (ce depot) ne contient que l'enveloppe : plein ecran,
   telecommande, ecran allume. Il change rarement. Depuis la v1.1, il
   verifie au lancement le fichier `quiztv-androidtv-update.json` publie
   sur la page du jeu ; si une version plus recente y est annoncee, il la
   propose, la telecharge, verifie paquet et version, puis Android
   demande une confirmation a la telecommande. Une application installee
   hors Play Store ne peut pas se mettre a jour en silence : c'est une
   protection d'Android, pas un choix du jeu. La premiere fois, Android
   demande aussi d'autoriser Quiz TV a installer des applications
   (reglage unique).
   Le code de version de l'APK augmente tout seul a chaque build
   GitHub Actions (1000 + numero du run), donc chaque push ici produit
   une mise a jour installable par-dessus, sans desinstaller.

### Activer la publication automatique de l'APK (une seule fois)

Le workflow construit l'APK a chaque push, mais pour le deposer sur la
page du jeu (depot `Quiz-TV`), il lui faut un droit d'ecriture limite :

1. Sur GitHub : photo de profil > Settings > Developer settings >
   Personal access tokens > Fine-grained tokens > Generate new token.
2. Repository access : Only select repositories > `Quiz-TV`.
   Permissions > Repository permissions > Contents : Read and write.
   Rien d'autre. Choisir une duree longue, noter la date d'expiration.
3. Dans le depot `Quiz-TV-AndroidTV` : Settings > Secrets and variables >
   Actions > New repository secret, nom `PAGES_DEPLOY_TOKEN`, valeur le
   jeton. Ne jamais mettre ce jeton dans le code, un ZIP ou un message.
4. A partir de la, chaque push sur ce depot publie automatiquement
   `quiztv-androidtv.apk` et `quiztv-androidtv-update.json` sur la page
   du jeu, et la tele propose la mise a jour au prochain lancement.
   Sans ce secret, l'etape de publication est sautee proprement et l'APK
   reste dans les artifacts GitHub Actions, a installer a la main.

Depot separe du depot `Quiz-TV` qui heberge le site GitHub Pages : ne pas
melanger les deux, sinon le site du jeu serait ecrase.


## v1.2 : paysage TV sans défilement

L’application force le paysage, ouvre le jeu avec `?tv=1` et empêche tout défilement lors de la navigation à la télécommande. L’accueil, le salon, les questions, l’avancée et le podium tiennent sur un seul écran.

## v1.2.1 : correction workflow

- Le secret de publication est teste dans le script de l etape, car le contexte secrets est interdit dans les conditions if de GitHub Actions.

## v1.2.2 : correction compilation

- `PackageInstaller.EXTRA_INTENT` n'existe pas : l'intent de confirmation d'installation se lit avec `Intent.EXTRA_INTENT`, comme l'exige Android.

## v1.3 : voix native des questions

- L'option « Voix Google » fonctionne dans l'APK : la WebView n'ayant pas
  la synthèse vocale de Chrome, l'application expose un pont natif
  `QuizTVNative` (TextToSpeech Android, moteur Google en priorité, voix
  française locale, repli sur le moteur par défaut de la télé).
- La question est lue à voix haute, la musique baisse pendant la lecture,
  pause et révélation coupent la voix, reprise relit la question.
- Nécessite le jeu v14 ou plus sur GitHub Pages (le pont est utilisé par
  la page). Si aucune voix française n'est installée sur la télé, Android
  peut proposer de la télécharger dans ses réglages de synthèse vocale.

## v1.3.1 : synchro voix et chrono

- Le pont `QuizTVNative` signale maintenant le vrai démarrage de la
  lecture (`onStart`) : avec le jeu v16, le chrono de chaque question
  part au premier mot de la voix, au lieu de partir avant elle sur les
  premières questions.
- Préchauffage silencieux du moteur vocal dès l'initialisation et dans
  le salon (`prepare()`), pour que la première question démarre net.
- Nécessite le jeu v16 sur GitHub Pages pour la synchronisation du
  chrono ; avec un jeu plus ancien, la voix fonctionne comme avant.
