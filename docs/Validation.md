# Dengar 2.5.0 validation

## Current release

70 Android unit and Robolectric tests passed. Release lint completed with zero errors and seven warnings. Seven Node tests passed including the two-peer simulation for mutual consent, translated-only playback, sequential reading, voice failure, manual mic mute, full-screen subtitles and return to ordinary audio. Speech output and WebRTC transport are simulated in those tests. Real audio quality, service availability, mobile browser handling and timing require the [two-device test](Connect.md).

The signed build was installed and launched on the Motorola. The new guest page was reachable via HTTPS and the paired host created a fresh unsent invite.

## Earlier release notes

## What ran in the build workspace

Built on Windows with JDK 21.0.8, Gradle 8.11.1, Android SDK 36 and Build Tools 36.0.0. The universal release APK was assembled and signed locally. These automated tests use controlled service results. The phone checks below are separate. A small sample does not establish an accuracy rate, general latency or offline support.

| Check | Result |
|---|---|
| [SessionTest](../app/src/test/java/app/dengar/voice/SessionTest.java) | 35 passed in release. Uses a virtual clock to test revisions, confirmation, stale callbacks, reversed translation completion, failure and retry, repeated speech, timeouts, 125 consecutive phrases, ten minutes of virtual silence followed by new speech and cancellation during restart, clear and close. |
| [ScreenTest](../app/src/test/java/app/dengar/voice/ScreenTest.java) | 16 passed in release including Hindi input switching. Includes all 65,536 PCM16 values, held previews, original text folding, active switches, swiping and Urdu direction. Robolectric UI with fake speech and ML outputs. Exercises permission grant and denial, setup failure, stop, copy, clear, retry, background, rotation and small windows. |
| [ManifestTest](../app/src/test/java/app/dengar/voice/ManifestTest.java) | 5 passed in release. Real activity launched in Robolectric on API 26 and 36, permission set checked and speech adapter exercised using a shadow recognizer. |
| [LanguageTest](../app/src/test/java/app/dengar/voice/LanguageTest.java) | 11 passed in release. Covers tab selection, stale callbacks, model failures, ordered history, timing and the standalone idiom correction. |
| Totals | All 47 release tests passed. No skipped tests. |
| Lint | Zero errors. Two additional lint suggestions concern using a compatibility switch widget. Release flagged the empty-state layout parent. It also holds the transcript rows inserted at runtime. Lint also suggests using RequiresApi for SoftVoice. The Android 13 check runs before opening the microphone pipe. |
| Package | `app.dengar.voice`, code 19, min API 26, target API 36. Arm64, Armv7, x86 and x86_64. Confirmed release package, launcher, permissions and native architectures with `aapt dump badging`. |
| Signing | APK Signature Schemes v2 and v3 verified with Build Tools `apksigner`. `zipalign -c -P 16 4` passed. Signing certificate SHA-256 is `db5fc14932948d04256cb4aec9a476da2fee772c7c0cea964b118b7e9252920e`. |

The release checksum is supplied alongside the APK. Verify with `Get-FileHash .\Dengar-1.4.0.apk -Algorithm SHA256` in PowerShell. The generated reports are in `app/build/reports/tests/` and `app/build/reports/lint-results-release.html` after a build. See the [build instructions](../README.md).

## Connect trial

The local Node test verifies the guest page syntax, invite roles, rejection of bad tokens, duplicate offers and expiry. The HTTPS guest page returned HTTP 200. The Motorola paired and created an invitation. Android WebView needed audio routing permission, added in 2.0.1. See [Connect checks](Connect.md) for separate real-device validation.

## Phone trial

Select Hindi output with Indonesian input and say “apa kabar”. Verify mint “aap kaise hain?” under the Hindi translation with the original folded.

In Smart Hindi say “मुझे कल ऑफिस जाना है”. Expand Show original and check Hindi and mint Hinglish appear together. Collapse and verify both hide.

Verify Read aloud starts off. Enable it and try each output language. Check one reading per settled phrase including retained unconfirmed translations, ordered reading of distinct overlapping speech, no replay after 15 seconds of silence, resumed audio for new speech after a pause, cancellation via Stop, and no acoustic feedback. Audio playback requires a phone test.

Select Smart Hindi and say “मुझे पानी चाहिए”. Check for Indonesian meaning “Saya ingin air”. In a 1.6.0 mixed speech trial the provider captured the loanwords, but ML Kit mistranslated the future day and meeting confirmation. Version 1.6.1 adds limited Hindi normalization for these contexts.

### Earlier release

Motorola Edge 30 Ultra, Android 15, Google speech recognition. Installed the signed 1.4.0 update over 1.3.0 and verified launch and version code 6. The phone owner reported that translation worked as intended in a short test after switching apps and locking the screen. Long sessions and battery use remain unmeasured.

The first release recognized three Indonesian phrases on the phone. “Terima kasih” became “thank you”. “Baik-baik saja” became “it's fine”, which depends on context. “Apa kabar” became “how news”, a literal translation error. Version 1.4.0 labels a correction for this exact greeting as **Phrasebook** in all tabs. Exclude that entry from model accuracy and timing. The first release had no timing instrumentation.

Version 1.4.0 measures the time between dispatching final text to ML Kit and its callback. When the Android end-of-speech signal is available for the same live turn and language, the app also reports end signal to completed translation. Tapping the blue card reveals the measurements. The bulk copy menu provides a text report. Backfilled rows have translation timings only. Retries and phrasebook rows are excluded. These are app-side callback durations. They exclude acoustic endpoint detection delay and display refresh.

### Soft voice and readable drafts

Compare the same phrases with both microphone modes at the same distance and in the same room. Keep volume and pauses consistent. Note quiet words dropped, false recognition from noise and any fallback to the standard mic. Check that the previous translation remains marked Draft while a revision processes. The source should stay folded until you tap Show original.

### Simulated UI

The screens below come from Android views rendered by Robolectric. Example translations were supplied by the tests.

<img src="screens/ready.png" alt="Ready to listen" width="205"> <img src="screens/draft.png" alt="Final and draft translations while listening" width="205"> <img src="screens/final.png" alt="Stopped with two translations" width="205">

<img src="screens/hindi.png" alt="Hindi tab" width="205"> <img src="screens/urdu.png" alt="Urdu tab" width="205">

[Small-screen network interruption](screens/network.png)

## Real-device check

Use nonsensitive speech in a place where everyone within earshot consents. Record the phone model, Android version, default speech service and version, installed languages, network type and whether this is the first model download. Keep a written reference of what was spoken. Bring an Indonesian–English speaker into the review if possible.

1. Install the signed APK and confirm that launch alone never opens the microphone. Deny access, retry and test the Settings link. Grant while in use. Verify that **Preparing translation** precedes speech capture on first setup and that pressing Cancel will not begin recording later.
2. Wait for **Listening** and check the system microphone indicator on supported phones. Speak each phrase below at conversational speed. Pause until **Listening** returns. Repeat each phrase three times in quiet, then with moderate ordinary background noise. If possible include two speakers with different accents.
3. Watch the **Draft** while speaking. Some services provide no partial results. If drafts appear, each revision should replace the same row, with no repeated prefix and no earlier translation replacing the latest final. Confirm that a new row is added exactly once per recognized utterance. Repeat one phrase intentionally.
4. Stop mid-phrase and after a natural pause. A real final may arrive during **Finishing**. An unfinished phrase must remain visible as Unconfirmed and stay out of final copies. Confirm that the microphone indicator clears and that listening never restarts on its own. Check English, Indonesian and paired copy in a temporary note. Clear, wait 20 seconds, and verify no prior rows return.
5. While listening, tap Hindi, then Urdu, and return to English. Verify that the same Indonesian source remains in each tab. Check translation direction with native readers and test the swipe shortcut. During a model download, spoken phrases should stay available for later translation.
6. Separate recognition from translation. Compare recognized Indonesian with the spoken reference first. Then judge the English against the actual Indonesian on screen. Mark names, times, numbers, negation and requests individually. A translation can convey the recognized text correctly even when the recognizer misheard the speaker.

| Speak this | Example meaning to check |
|---|---|
| Selamat pagi. Apa kabar? | Good morning. How are you? |
| Saya tidak mau kopi, saya mau teh. | I don’t want coffee. I want tea. |
| Kereta ke Bandung berangkat jam setengah tujuh pagi. | The train to Bandung leaves at 6:30 a.m. |
| Harganya lima belas ribu rupiah, bukan lima puluh ribu. | It costs 15,000 rupiah, not 50,000. |
| Besok saya akan bertemu Rina di Surabaya. | Tomorrow I’m meeting Rina in Surabaya. |
| Tolong jangan buka pintunya dulu. | Please don’t open the door yet. |
| Aku nggak bisa datang karena hujan deras. | I can’t come because it’s raining heavily. |

### Failure drills

| Scenario | Expected behavior |
|---|---|
| Silence or unintelligible noise | No manufactured final from a draft. Pause for at least a minute. Verify the last translation stays readable and a new phrase appears without pressing Start. Tap Stop and verify the microphone stays off. Real providers can misrecognize noise as speech. Record any false finals. |
| Short and long pauses within a sentence | Observe the service’s boundary choice. Record any missing first words after restart or context split across lines. |
| Airplane mode before first model setup | Without a cached model, expect a setup failure or timeout. Cancel must never open the mic. Restore connectivity and retry. |
| Connection drops after setup | A network-dependent speech service should show a recoverable error if it reports one. A local provider might continue. Neither outcome establishes general offline support. Final rows should survive. |
| Call, Home, rotation or screen lock | Confirm capture continues after Home, rotation and lock. Speak a new phrase in each state. Verify the result is present when reopening Dengar. Stop from the notification and check that the mic indicator clears. Calls can interrupt microphone access. |
| Missing speech service, unsupported language or blocked microphone | Use a spare test device or profile if available. Check for guidance with no endless restart. Restore the provider or permission and retry. |
| Translation failure | If encountered, confirm that the source remains, recheck model access and retry the same row. Tests also inject a failure deterministically. |

### Measuring responsiveness

Use an external stopwatch or a consented test video that does not take the app’s microphone. Separate first model setup from warmed sessions. Note the time from speech onset to first source draft and first English draft, then speech end to final English and to the next **Listening**. Report the median and 95th percentile per condition, the number of trials without drafts and the number of missed phrases. Do not count a missing draft as a zero-delay result.

Use the following log for each pass. Leave unobserved values blank.

| Device and condition | Phrase and trial | Recognized Indonesian | English output | First English draft (ms) | Final delay (ms) | Meaning and errors |
|---|---|---|---|---|---|---|
| | | | | | | |

Treat an unconfirmed draft in the clipboard, a stale overwrite, wrong order, unexpected microphone restart or continued capture after Stop as a release blocker. Use actual phone results to decide whether the speech provider and phrase boundaries are good enough for personal use.
