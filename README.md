# VEIL

<img align="right" width="220" src="docs/home.png" alt="VEIL home screen in Ukrainian">

Encrypt a short message, embed it in a PNG image or a WAV recording, then measure what changed. VEIL runs locally on Android 11 and later. The interface is in Ukrainian.

### Try it

1. Choose **Сховати** and select a PNG or a 16-bit PCM WAV. You can also record a voice clip.
2. Choose a protection mode, enter a message and save a separate file.
3. Select **Порівняти з оригіналом** to inspect the changes. For images, VEIL shows a difference map, MSE and PSNR. For audio, it shows waveforms, spectrograms and SNR.
4. Open the saved copy with **Відкрити** to recover the message.

Send the original file as a document. Resizing, transcoding and lossy compression can destroy the embedded data.

<br clear="right">

### Protection modes

| Mode | How it works |
| --- | --- |
| Password | Argon2id derives an AES-256-GCM key from a passphrase. |
| Recipient | HPKE uses X25519, HKDF-SHA256 and AES-256-GCM. Exchange public keys as QR images and check fingerprints independently. |
| Device | Android Keystore restricts key use to the device with screen-lock authentication. Removing the app can make messages inaccessible. |

### Local transfer

Open **Передавання** and scan the session QR code in a browser on the same trusted network. VEIL Bridge accepts PNG and WAV files up to 16 MiB. Sessions last ten minutes. The browser transfers files over HTTP without TLS. Keep the session link private.

### Build

Open the repository root in Android Studio with SDK 37 and Build Tools 36.0.0 installed. Use the included Gradle wrapper with a compatible JDK, such as JDK 17.

```sh
./gradlew assembleDebug
```

On Windows, use `gradlew.bat`. For the core instrumentation tests, connect an Android device or emulator and run:

```sh
./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=ua.veil.AnalysisTest,ua.veil.MediaTest,ua.veil.BridgeTest
```

The audio test uses a synthetic PCM signal. The optional experiment suite requires additional local fixtures and a paired emulator setup. The Windows helpers in `tools/` require Node.js, ADB and debug builds.

### Limitations

This is an educational project. The sequential LSB layout and recognizable header make embedded data detectable. HPKE base mode does not authenticate the sender. The implementation has not undergone an independent security audit.
