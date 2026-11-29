# ViPER4Android — fork LibreHU

Fork de [ViPER4Android](https://github.com/likelikeslike/ViPER4Android) (interface Material 3 de ViPER4Android FX)
pour les autoradios Jancar / Autochips AC8257 sous LibreHU. Point de départ : le commit amont `f05926f` (« doc: Add
priv-app SELinux rules note »), puis l'amont fusionné jusqu'à `99dcea9` (version 2.1.2, 18/11/2026 : réglages renvoyés en entier, convolution et DDC compris, à chaque nouvelle session audio). Le moteur audio (module ViPERFX_RE) n'est pas modifié ; le fork ajoute l'intégration
LibreHU et un écran pour le processeur audio de l'autoradio.

Ce fichier liste **toutes** les modifications LibreHU par rapport à l'amont, branche par branche. Le `README.md`
d'amont reste celui du projet (plus une section de captures d'écran sur `librehu-service`).

## Branches

| Branche | Contenu | Publiée par LibreHU Apps |
|---|---|---|
| `main` | amont + icône thémable + demande de root groupée + journal sans plantage | non |
| `vehicle-audio` | `main` (ancien) + écran Audio véhicule (ivi-services de Jancar, puis LibreHU-service) | non (fusionnée dans `librehu-service`) |
| `librehu-service` | `main` + `vehicle-audio` + thème du launcher + signature, versions et CI LibreHU | **oui** (édition LibreHU-service) |

Les modifications se font sur `main` (ou `vehicle-audio` pour l'écran audio), puis `main` est fusionnée dans
`librehu-service` (fusion, jamais de réécriture d'historique).

## Modifications sur `main`

| Fichier | Modification |
|---|---|
| `app/src/main/AndroidManifest.xml` | méta-donnée `org.librehu.themed_icon` → `@drawable/ic_launcher_monochrome` : LibreHU Launcher dessine l'icône dans les couleurs de son thème |
| `app/src/main/AndroidManifest.xml` | récepteur `librehu.RootRequestReceiver` (action `org.librehu.action.REQUEST_ROOT`, permission de signature `org.librehu.permission.ROOT_REQUEST` déclarée ici aussi : seule une appli signée avec la clé LibreHU peut l'envoyer) |
| `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/build.yml` | APK publié en **release** optimisée par R8 (sans renommage, `-dontobfuscate`), signée avec la clé LibreHU ; avant, une build debug de 70 Mo |
| `app/src/main/java/com/llsl/viper4android/librehu/RootRequestReceiver.kt` | root demandé une fois pour toutes (voir plus bas) |
| `app/src/main/java/com/llsl/viper4android/librehu/Su.kt` | arguments de `su` : `su -c`, ou `su 0 sh -c` pour le vieux `su` d'AOSP (voir plus bas) |
| `app/src/main/java/com/llsl/viper4android/utils/RootShell.kt` | essaie aussi `su 0 sh -c` quand `su -c` est refusé par le vieux `su` d'AOSP |
| `app/src/main/java/com/llsl/viper4android/utils/FileLogger.kt` | journal fichier indisponible (dossier de données d'un ancien UID après réinstallation) : journal Android seulement au lieu d'un plantage au démarrage, avant que le récepteur de démarrage lance les effets |
| `app/src/main/AndroidManifest.xml` | alias `.librehu.SoundSettingsEntry` de l'écran principal (action `com.android.settings.action.EXTRA_SETTINGS`, rubrique `com.android.settings.category.ia.sound`) : entrée « ViPER4Android » dans la page Son des Paramètres d'Android, qui ne montre que celles des applis système (ROM LineageOS de LibreHU) ; icône `ic_qs_master` teintée |
| `app/src/main/res/values/strings_librehu.xml`, `values-fr/strings_librehu.xml` | résumé de cette entrée (anglais, français) |
| `README_LIBREHU.md` | ce fichier |

Le suivi du thème du launcher avait été essayé sur `main` (`2044b76`) puis retiré (`b45f139`) : il vit sur
`librehu-service`, avec le reste de l'intégration.

## Modifications sur `vehicle-audio` (fusionnées dans `librehu-service`)

| Fichier | Modification |
|---|---|
| `app/src/main/java/com/llsl/viper4android/headunit/VehicleAudioScreen.kt` | écran **Audio véhicule** : volume maître, sourdine et volume maximal, balance / fader et niveau de chaque haut-parleur, « Tonalité gérée par ViPER4Android », graves / médiums / aigus (pas de 1 dB ; fréquence et Q sur ROHM BD37534), loudness 0..20 dB (fréquence et coupe-aigus sur BD37534), caisson (niveau à partir de la base de la carte comme Jancar : A0 −10 dB, A1 −5 dB ; passe-bas, phase et sortie sur BD37534), gain de l'entrée Android, interrupteur de l'ampli externe (sortie REM), recharger depuis l'autoradio, valeurs par défaut ; avec un LibreHU-service plus ancien que l'API 10, l'ancien écran (pas de 2 dB) |
| `…/headunit/VehicleAudioViewModel.kt` | état de l'écran, lecture / écriture des réglages par le service ; bandes d'égaliseur inexistantes de la ROHM BD37534 masquées ; API 9 : gain de l'entrée Android (0..+8 dB, 0 par défaut, valeur Jancar de la carte rappelée), carte et processeur de son détectés, avis si la puce n'est pas pilotée |
| `…/headunit/LibreHuClient.kt` | liaison à LibreHU-service (`org.librehu.service`, AIDL) ; d'abord ivi-services de Jancar, remplacé par LibreHU-service |
| `app/src/main/aidl/org/librehu/service/ILibreHuService.aidl`, `ILibreHuCallback.aidl` | copie de l'API publique de LibreHU-service (API 10 depuis le 29/11/2026 : `getAudioAdvanced` / `setAudioAdvanced` ; `getBluetooth` déclaré `IBinder` pour éviter les parcelables Bluetooth) |
| `…/ui/navigation/ViperNavigation.kt`, `…/ui/screens/main/MainScreen.kt` | entrée « Audio véhicule » dans l'écran principal et sa route |
| `app/src/main/res/values/strings_headunit.xml` | textes de l'écran (messages : service absent, service ne pilotant pas le matériel, contact coupé) |

Le processeur audio de l'autoradio est **après** le mixeur d'Android : ses réglages s'appliquent à toutes les sources,
alors que les effets ViPER ne traitent que l'audio d'Android.

## Modifications propres à `librehu-service`

| Fichier | Modification |
|---|---|
| `…/ui/theme/LibreHuTheme.kt`, `…/ui/theme/Theme.kt` | clair / sombre et couleur d'accent de LibreHU Launcher (`content://org.librehu.launcher.theme/theme`, diffusion `org.librehu.action.THEME_CHANGED`), donc sombre avec les phares quand le launcher est en automatique |
| `…/librehu/LauncherLook.kt`, `…/ui/theme/Theme.kt` | **styles de LibreHU Launcher** (colonne / extra `style` : `factory` = Modularer Infotainment-Baukasten, `ambient` = LHU-Link) : fond et barre de titre noirs, panneaux presque noirs, coins carrés, le launcher choisit (rien à régler dans ViPER) |
| `…/ui/screens/main/MainScreen.kt`, `…/ui/screens/main/EffectSections.kt` | dans ces styles, filet de la couleur d'accent sous la barre de titre et cadre autour des cartes d'effets (accent en LHU-Link, gris foncé en Modularer Infotainment-Baukasten) |
| `…/librehu/KeyClick.kt`, `…/ui/MainActivity.kt`, `app/src/main/res/raw/click_*.wav`, `third_party/` | **son des touches** choisi dans le launcher (colonne / extra `click`, `off` = aucun) ; 26 sons : LibreHU (synthétisés), Kenney « Interface Sounds » (CC0, [kenney.nl](https://kenney.nl/assets/interface-sounds), WAV de [Calinou/kenney-interface-sounds](https://github.com/Calinou/kenney-interface-sounds) par Hugo Locurcio), AOSP (Apache 2.0) ; détails dans `third_party/KEYCLICK-SOUNDS.md` |
| `app/build.gradle.kts` | signature par la clé commune des applis LibreHU (`keystore/librehu.jks`), `versionCode` = nombre de commits (lu par `providers.exec`, compatible cache de configuration) |
| `keystore/` | clé de signature commune et son README |
| `.github/workflows/build.yml` | CI : APK signé, pré-version roulante par branche avec `release.txt` (version lue par LibreHU OTA), 15 dernières versions gardées |
| `README.md`, `docs/screenshots/main.png` | section de captures d'écran |
| `app/src/main/res/values-<langue>/strings*.xml` | **traductions** dans les 18 langues d'Open Headunit (es, it, pt-PT, pt-BR, nl, cs, ro, ru, uk, tr, ko, zh-CN, zh-TW, vi, th, hi, id, ka) et en français : interface, écran Audio véhicule, entrée des Paramètres d'Android et aide des effets ; ru et zh-CN complètent celles de l'amont. Traduites par IA (Claude) : corrections bienvenues (issue ou pull request) |
| `.gitignore` | sorties de build |

## Root : demandé une fois pour toutes

Les fonctions root de ViPER (journal de débogage, etc.) passent par SuperSU, qui accorde le root appli par appli.
L'assistant de premier démarrage de LibreHU Launcher (« Autoriser le root pour toutes les applis LibreHU ») interroge
chaque appli LibreHU l'une après l'autre : `RootRequestReceiver`, sur `org.librehu.action.REQUEST_ROOT` envoyé à ce
paquet, lance une fois `id` par `su` (SuperSU affiche la demande de ViPER, à accorder avec « Se souvenir »), puis répond
`org.librehu.action.ROOT_RESULT` (extras `package`, `granted`) au paquet indiqué dans `reply_to`. Rien d'autre que
`id` n'est lancé ; une seconde demande dans les 20 s est ignorée.

Le vieux `su` d'AOSP de certaines ROM Jancar (`/system/xbin/su` : `su [UID [COMMANDE…]]`) refuse `-c` avec « invalid
uid/gid » : `RootRequestReceiver` passe par `librehu/Su.kt` (`su -c id`, ou `su 0 sh -c id` pour ce `su`, reconnu une fois
par `su -v`, sans demande de root) et `utils/RootShell.kt` (code amont, modifié : marqué `LibreHU fork`) essaie
`su 0 sh -c id` quand `su -c id` reçoit ce refus, puis garde cette forme.

## Version de l'appli et version du pilote

L'appli envoie au démarrage et à chaque remise sur ON tout son état d'un bloc (`PARAM_SET_FULL_PARAMS`, structure
`viper::ViPERParams`). Le pilote ViPERFX_RE le refuse si la taille diffère de la sienne
(`value.byte_count != sizeof(viper::ViPERParams)` dans `ViPER.cpp`) : aucun effet n'est alors appliqué, et seuls
les réglages touchés un par un passent. L'appli et le pilote doivent donc être de la même version. Le zip
`viper4android-re` de LibreHU-flashablesZips et le zip des ROM LineageOS installent le pilote **v2.1.2** (18/11/2026 ;
structure de 1156 octets, avec le « quadric tube simulator », la même qu'en 2.1.1 : la 2.1.2 ne corrige que Pure Bass+) :
l'appli suit l'amont jusqu'à la 2.1.2 (`99dcea9`). Une appli restée en 2.1.0
(1144 octets) donnait « effets cochés mais non appliqués » après un redémarrage ou un OFF / ON.

## Suivre l'amont

```
git remote add upstream https://github.com/likelikeslike/ViPER4Android
git fetch upstream
git checkout main && git merge upstream/main
git checkout librehu-service && git merge main
```

Licence : celle du projet amont (voir `LICENSE`).

**Style rétro et police de LibreHU Launcher** : quand le launcher est en style rétro (les couleurs d'un afficheur
d'autoradio tirées de sa couleur d'accent, couleur RGB comprise), cette appli prend sa palette (jour ou nuit) ; quand
la **police d'afficheur à segments** y est choisie (dans tous les styles), cette appli la prend aussi, en majuscules
sans accents (« LibreHU Seg14 », tirée de DSEG14 © keshikan, SIL Open Font License 1.1, voir
`third_party/DSEG-LICENSE.txt`). Le launcher publie le style, la police et la palette par
`content://org.librehu.launcher.theme/theme` (colonnes `style`, `font`, `background`, `surface`, `surface_high`,
`on_accent`, `text`, `text_dim`) et par la diffusion `org.librehu.action.THEME_CHANGED` (mêmes noms en extras).

## Contact

[librehu@proton.me](mailto:librehu@proton.me)
