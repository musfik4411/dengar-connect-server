# Dengar

## In-person translation · 3.4.0

Open Dengar, choose the spoken language in the first row and select your translation below it. Start listening and wait for **Listening**. In Indonesian mode, drag across the transcript and release to change the translation language. A short drag or a cancelled gesture keeps the current language. The microphone button and reading controls are outside the swipe area.

Tap **Aa** for Compact, Comfortable or Large text. This preference stays on the phone. **Show original** reveals the recognized words. Scroll back to read older translations, then use **↓ Latest** to follow new ones again. Draft and unconfirmed text can change. Tap a finished card to inspect its translation timing.

This mode works independently of Render. Model downloads, Android speech recognition and read-aloud voices can require internet access.

## Connect

After joining, use Full screen for a scrollable video caption overlay. Translated voice is optional and requires both participants to opt in each call. Read the [voice guide](docs/Connect.md) for the two-device test, microphone echo guard, speech provider privacy and browser limitations. The original audio is muted for playback while active, but it is still transmitted to the other device.

## Local vocabulary

The 2.4 glossary includes 1,276 distinct entries (426 Hindi/India, 847 Indonesian/Indonesia, 3 shared) and 1,755 distinct matching forms. A plus sign on the language field keeps common words translatable. The first 150 priority hints per language are supplied where supported. Amber marks words in the bundled glossary in captions, chat and translator cards. See app/src/main/assets/local-words.txt. Each row contains a speech hint language, preferred name and optional aliases separated by vertical bars. Rebuild and restart the guest server after editing. Android 13+ recognition hints are optional for providers. A few common Hindi and Indonesian phrases use conversational templates. Other translations use temporary number markers and retry the unmodified input if markers are lost. This may add latency. Terms can be ambiguous and recognition may still miss them. No model training or extra vocabulary service is used.

**[Dengar Connect · video calls and contact pairing](docs/Connect.md)**. The optional call mode supports a hosted Render signaling server or a temporary PC server. It adds CAMERA for video calls and MODIFY_AUDIO_SETTINGS for WebView call routing. The standalone translator is described below.

A one-screen personal translator for spoken Indonesian and written English, Hindi or Urdu. Android handles speech recognition. Google ML Kit translates the recognized text on the phone. No API key, developer account, backend or paid subscription is needed for this build.

[Design, costs and alternatives](docs/Architecture.md) · [Test results and phone checklist](docs/Validation.md)

Choose **Smart Hindi** for Indonesian output only. Choose **Speak Indonesian** to restore the previous output tab. Each direction has its own temporary transcript. Copy and Clear apply to the visible direction. Switch between sentences and wait for Listening before speaking again. Switching restarts recognition and may miss words. Hindi requires Hindi speech support on the phone.

Smart Hindi asks Android 14+ for balanced switching between hi-IN, en-IN and ur-IN. Providers may ignore it or require speech packs. Language or client errors trigger a basic Hindi retry. Hindi mixed with Latin or Urdu script uses a small vocabulary list before translation. Pure Latin text is assumed English and Arabic script is assumed Urdu. Romanized Hindi, names, slang and ambiguous words can be mistranslated. The additional Urdu model may download on demand. No new account is required.

## Hinglish reading aid

With Indonesian input and Hindi output, mint Hinglish appears directly below each Hindi translation even when the original is folded. In Smart Hindi, tap Show original. A mint line below the Hindi text shows an informal Roman spelling such as “mujhe kal office jaana hai”. It runs locally using letter rules and a small list of familiar spellings. Names, complex consonants and omitted vowels can be approximate. Existing English and Urdu script are retained. The line is hidden when there is no change. Translation, copy, and playback use the original session data.

## Read aloud

The bottom switch starts off and stays selected while the app process lives. New settled translations play at 0.87× requested speed using Android text-to-speech. Changing drafts and past results are skipped. Check wording rows may be spoken. If the provider ends a phrase with silence or no match, a saved unconfirmed translation can be spoken after another 800 ms. It remains marked Unconfirmed and excluded from bulk copy. Recognition continues independently during playback, with the usual short restarts between utterances. Audio is queued in utterance order. Soft voice requests hardware echo cancellation when available. Repeated playback fragments (including English with omitted articles) are ignored during playback and for 900 ms afterward, which can suppress intentional repeats. Distinct overlapping phrases queue behind the first reading. During a queued reading, further overlapping input stays text-only to prevent feedback chains. Soft voice requests communication capture when Read aloud is enabled before listening. During playback it bypasses extra gain and requests 45% speech volume without changing device volume. Both the source and the translation are checked against speech playing during capture. Similar phrases can be skipped and distorted echoes can slip through. Echoes can still appear in text. Use headphones or lower media volume if needed. Stop or switch language to cancel. The selected speech engine may send translated text online, and speech may be audible while locked. Check media volume and installed voice data if silent.

## Install and speak

1. Use an Android 8.0 or newer phone with a microphone and a working speech recognition service that supports Indonesian. Connect to Wi-Fi for first use. If voice typing is unavailable, check the phone’s default voice input service and its Indonesian language settings. The Settings path varies by manufacturer.
2. Transfer the supplied **Dengar-2.6.1.apk** to the phone, open it in Files and choose **Install**. If Android asks, allow installation from that file manager for this install and turn it off afterward. Keep Play Protect enabled. An alternative for an already authorized USB device is `adb install -r Dengar-2.6.1.apk`. No developer mode is needed to open the file normally.
3. Pick **English**, **Hindi** or **Urdu** at the top. Tap **Start listening**, review the notice, continue and allow microphone use while using the app. Allow notifications for a Stop action while locked. Translation setup can download [around 30 MB of model data](https://developers.google.com/ml-kit/language/translation/android), per required language, including over mobile data. The mic stays off during initial setup. Cancel stops the listening request. A model download already in progress may finish.
4. Wait for **Listening**. Say “Selamat pagi. Apa kabar?” Each blue card shows the translation. Use **Show original** to reveal the spoken Indonesian for that phrase and **Hide original** to fold it again. Tap a tab or swipe horizontally across the transcript. Speech stays Indonesian. Switching preserves the current recording turn and translates earlier rows for that language. A new model may take time. An amber **Draft** can change as you speak. If Android stops without confirming the last phrase, its row stays visible as **Unconfirmed** until cleared. It is excluded from final copies. Some speech services only return text after a pause. **Final** means the recognizer finished the utterance. Check names, prices and negation yourself.
5. Pause and wait for **Listening** again. Tap **Stop listening** when done. A pending last phrase gets up to six seconds for confirmation. A failed translation leaves the Indonesian available with **Retry translation**. The transcript stays on screen across starts.
6. Copy a finished translation from the icon on its card, even while listening. After stopping, the toolbar copy menu offers the selected language, Indonesian or paired lines. Translation and pair options skip missing translations. Indonesian includes all confirmed source lines. The **trash** icon asks before clearing. Clear does not erase an existing clipboard copy.

**Soft voice** is enabled initially on Android 13 and newer. Tap the microphone mode in the top bar while stopped to switch to **Standard mic** if there is background noise or recognition fails. Soft voice uses short in-memory audio frames with up to 3× digital amplitude for very quiet samples. It cannot change hardware sensitivity or recover words buried in noise. [Android recognizers can ignore supplied audio](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE). Dengar falls back to standard capture on detected capture or pipe failures. No additional permission is required.

Tap a finished blue card to show the translation duration. An additional timing appears if Android signaled end of speech for that live result. The copy menu's **Test report with timings** includes the selected tab's source text, translations and available callback durations. It excludes drafts. These measurements omit the silence before Android detects speech end, plus rendering and display time.

The standalone greeting “Apa kabar?” has a marked **Phrasebook** correction after a literal mistranslation in the first device test. Longer sentences use the model. [ML Kit routes non-English pairs through English](https://developers.google.com/ml-kit/language/translation), so Hindi and Urdu can inherit an earlier translation mistake.

If permission is denied, tap **Open settings** and allow Microphone, return and start again. If setup fails, reconnect and check storage. If speech stops on a network or microphone error, fix the cause and repeat the unfinished phrase. Silence and no-match events restart recognition automatically until you tap **Stop listening**. Locking the phone and switching apps leave the microphone session running. Tap **Stop listening** in Dengar or its notification. If notifications are disabled or hidden, reopen the app to stop. Android can still interrupt a session for calls, microphone restrictions, lost services or process termination. No automatic restart after process death.

## Privacy and limits

- **Audio** goes to Android’s selected speech recognizer. [Android warns that a service may stream audio to remote servers](https://developer.android.com/reference/android/speech/SpeechRecognizer). The provider controls processing and retention. Dengar never saves audio. A user-started [microphone foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone) keeps translating even while locked. The notification contains no transcript.
- **Text** is translated by ML Kit locally. [Google describes model requests and performance and usage metrics](https://developers.google.com/ml-kit/terms). ML Kit says it does not send translation inputs and outputs to Google. This is separate from speech recognition. Dengar does not log or write transcripts to disk. It retains confirmed lines in memory across configuration changes. Process death loses them. Android may show the screen in Recents. Copy puts text on the system clipboard, marked sensitive. Clipboard history and sharing depend on your device.
- **Storage** includes the app, its first-use notice preference, cached SDK data and [downloaded models in app-specific storage](https://developers.google.com/ml-kit/tips/installation-paths). Clear removes the visible transcript. Android’s Clear storage or uninstall removes app data. Automatic backup is disabled.
- **Permissions** include `RECORD_AUDIO` at runtime and normal `INTERNET` and `ACCESS_NETWORK_STATE` for SDK downloads and network checks. FOREGROUND_SERVICE and FOREGROUND_SERVICE_MICROPHONE support microphone access after leaving the screen. WAKE_LOCK keeps the CPU available for speech callbacks and restarts during an active session. POST_NOTIFICATIONS enables the visible Stop control on Android 13+. AndroidX declares a signature-only permission for internal receivers. No location, contacts, files or account permission. The voice service can have its own permissions.
- **Scope** is single-speaker use. Long sessions can use extra battery, memory and network data. Copy and clear periodically. The app does not capture speech during handoffs. It cannot guarantee word-by-word updates, uninterrupted recording, accuracy, latency or offline operation. See [validation notes](docs/Validation.md) for simulated tests and real device checks.

## Build from source

Use Java 21, Android SDK Platform 36, Build Tools 36.0.0 and the included Gradle 8.11.1 wrapper. Android Gradle Plugin 8.10.1 compiles Java 17 source with min SDK 26 and target SDK 36. The only direct app library is `com.google.mlkit:translate:17.0.3`. Tests use JUnit 4.13.2 and Robolectric 4.16.1. Platform Tools are optional for USB installs.

Set `JAVA_HOME` and `ANDROID_HOME` to the JDK and SDK directories, or open the project in Android Studio with those settings. First source build needs access to the Gradle distribution, Google Maven and Maven Central. The wrapper pins a SHA-256. Robolectric fetches Android 8.0 and 16 test runtimes. Automatic Android SDK installation is disabled. No Cloud Console, Firebase configuration, service key, billing or proprietary backend is needed.

From the project root in PowerShell on a configured Windows computer, run

```powershell
.\gradlew.bat testDebugUnitTest testReleaseUnitTest lintDebug lintRelease assembleDebug assembleRelease
```

On macOS or Linux use `sh gradlew` with the same tasks. Output paths are `app/build/outputs/apk/debug/app-debug.apk` and `app/build/outputs/apk/release/app-release-unsigned.apk`. A debug APK installs directly, with a different signing identity from the supplied personal APK. Only install a signed APK. A different certificate requires uninstalling the previous app or using another application ID.

### This Windows workspace

The build used the existing Microsoft OpenJDK and Android SDK plus an approved project-local Gradle distribution and caches. The caches are excluded from the source archive. The following commands reuse this workspace after the initial build, including a short path workaround for spaces in Robolectric’s runtime path.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\openjdk\jdk-21.0.8'
$env:ANDROID_HOME = 'C:\Program Files (x86)\Android\android-sdk'
$env:ANDROID_USER_HOME = "$PWD\.build\android-home"
$env:GRADLE_USER_HOME = "$PWD\.build\gradle-home"
$fso = New-Object -ComObject Scripting.FileSystemObject
$env:ORG_GRADLE_PROJECT_roboRepo = $fso.GetFolder("$env:GRADLE_USER_HOME\robolectric").ShortPath
.\.build\gradle-8.11.1\bin\gradle.bat --offline testDebugUnitTest testReleaseUnitTest lintRelease assembleRelease
```

For a fresh checkout with spaces in the Gradle user directory, pass `-ProboRepo=C:\path-without-spaces\robolectric` pointing at a writable directory. Gradle’s `--offline` is a build setting. It says nothing about connectivity on the phone.

### Signing and updates

The delivered release APK is signed for personal installation. The matching private key is in `.signing/dengar.p12` in the original workspace. Its password is protected with Windows DPAPI for the current Windows user in `.signing/password.dpapi`. Keep both private and preserve that Windows profile for future updates. Neither file is bundled in the APK or source ZIP. The source archive alone cannot sign updates to this install.

After a successful release build, run `.\tools\Sign-Release.ps1` in PowerShell 7 on Windows. It reuses the local key, creates a new identity on a fresh checkout, verifies the signature and alignment and writes an APK and checksum under `dist/`. For an update, raise `versionCode` and `versionName` in `app/build.gradle` and pass a matching `-OutputName Dengar-2.6.1.apk`. On other systems use Android Studio’s signed APK flow with your own keystore.

## What to decide after a phone trial

The default assumes that the phone’s speech provider may process audio remotely and that model downloads may use mobile data. If local-only audio is essential, avoid sensitive speech and choose a strictly local recognition mode before use. The other decision is whether short phrase gaps are acceptable. The [design notes](docs/Architecture.md) describe options for continuous use and their trade-offs.
