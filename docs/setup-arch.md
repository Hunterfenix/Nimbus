# Setup su Arch Linux + installazione su Pixel (GrapheneOS)

Tutti i comandi sono letterali. L'SDK va in `~/Android/Sdk` (posizione standard, nessun `sudo`).

## 1. Pacchetti di sistema

```
sudo pacman -S --needed jdk21-openjdk android-tools android-udev unzip git
```

- `jdk21-openjdk`: AGP 9 richiede JDK ≥ 17; Gradle 9.9 gira su 17–25. Uso la 21 (LTS).
- `android-tools`: `adb` e `fastboot`. Non serve installare `platform-tools` dall'SDK.
- `android-udev`: regole udev con tag `uaccess`, così l'utente loggato usa l'USB del telefono senza root.

Se hai più JDK installati, controlla quale è attivo:

```
archlinux-java status
sudo archlinux-java set java-21-openjdk
```

## 2. Android SDK (solo command-line tools, niente Android Studio)

```
mkdir -p ~/Android/Sdk/cmdline-tools
curl -L -o /tmp/commandlinetools.zip https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
unzip -q /tmp/commandlinetools.zip -d ~/Android/Sdk/cmdline-tools
mv ~/Android/Sdk/cmdline-tools/cmdline-tools ~/Android/Sdk/cmdline-tools/latest
yes | ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --licenses
~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.2" "build-tools;36.0.0"
```

La cartella `cmdline-tools/latest/` deve chiamarsi proprio così: `sdkmanager` ricava la radice dell'SDK
dalla propria posizione. `android-37.2` è la piattaforma "minore" che Compose 1.13 richiede per compilare;
`build-tools;36.0.0` è la versione predefinita di AGP 9.5 (quella che usa davvero, anche se esiste la 37).
Se dimentichi un pacchetto, AGP lo scarica da solo al primo build (le licenze sono già accettate).

Android Studio è facoltativo (AUR `android-studio`): apre il progetto così com'è.

## 3. Clonare e compilare

```
git clone https://github.com/hunterfenix/nimbus.git ~/src/nimbus
cd ~/src/nimbus
printf 'sdk.dir=%s\n' ~/Android/Sdk > local.properties
./gradlew assembleDebug test
```

Il primo build scarica Gradle 9.9.3 e le dipendenze (~1 GB in `~/.gradle`) e impiega qualche minuto.
Poi è incrementale e usa la build cache.

## 4. Telefono: debug USB su GrapheneOS

1. Impostazioni → Informazioni sul telefono → tocca 7 volte "Numero build".
2. Impostazioni → Sistema → Opzioni sviluppatore → attiva **Debug USB**.
3. Collega il cavo **a telefono sbloccato**. GrapheneOS di default disattiva i dati USB a schermo
   bloccato (Impostazioni → Sicurezza → Porta USB-C).
4. Sul PC:

```
adb devices
```

Sul telefono compare "Consentire debug USB?": conferma (con "Consenti sempre da questo computer").
`adb devices` deve mostrare il seriale con stato `device` (non `unauthorized`).

## 5. Installare e avviare

```
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb shell am start -n io.github.hunterfenix.nimbus.debug/io.github.hunterfenix.nimbus.MainActivity
```

Il Pixel 8 Pro è `arm64-v8a`. La build debug ha applicationId `io.github.hunterfenix.nimbus.debug`,
quindi convive con la futura release firmata.

### Build ottimizzata (consigliata per l'uso quotidiano)

La build debug è molto più lenta: un'app "debuggable" gira senza compilazione AOT né baseline
profile, e senza R8. Per l'uso normale installa la release:

```
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

Finché non c'è il keystore della milestone 9 è firmata con la chiave di debug del PC che la
compila. Un APK firmato da un'altra macchina (per esempio quelli che ti mando io) non si può
installare sopra: prima `adb uninstall io.github.hunterfenix.nimbus`.

Per vedere i log dell'app:

```
adb logcat --pid=$(adb shell pidof io.github.hunterfenix.nimbus.debug)
```

(Qui c'è una sostituzione di comando `$( )`: è l'unica eccezione, serve a filtrare per processo.
L'alternativa senza: `adb logcat | grep -i nimbus`.)

Per disinstallare:

```
adb uninstall io.github.hunterfenix.nimbus.debug
```
