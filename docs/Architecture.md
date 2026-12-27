# How Dengar translates speech

## Decision

Use Android’s default recognizer with Indonesian `id-ID` or Hindi `hi-IN` and optional partial results. Send revised text and final utterances separately to the local ML Kit Indonesian → English, Hindi or Urdu models. Smart Hindi uses Indonesian output only. The recognizer starts in Hindi and requests balanced language switching on API 34+. SmartHindi selects the source by script and normalizes a small set of common words for Hindi. Separate English and Urdu clients load on demand. Switching input releases the active recognizer and swaps transcript lists. These choices keep the APK usable without our own server, account or subscription. They suit a phone with a working Indonesian speech provider and short, deliberate phrases.

The recognizer may rely on a network service. Its privacy, availability, ability to handle accents, and timing depend on the device. Translation quality is intended for everyday phrases. No speech accuracy, latency or offline result was measured here.

## Pipeline

```text
Start → first-use notice → Android mic permission → service check
                  ↓
ML Kit model ready? → download if needed → start one recognition turn
                                                ↓
                    Android mic capture and voice endpoint detection
                          ↙                                ↘
      changing Indonesian hypothesis                  final phrase
             ↓                                            ↓
 update one Draft row immediately              append a numbered Final row
 throttle local preview translation            translate fresh, update that row
             ↓                                            ↓
 accept only the current revision              open next turn after a short gap
```

| Component | Responsibility |
|---|---|
| [MainActivity](../app/src/main/java/app/dengar/voice/MainActivity.java) | Owns permission and first-use notice, clipboard and dialogs. Starts the service while visible and detaches rendering when offscreen. |
| [MicService](../app/src/main/java/app/dengar/voice/MicService.java) | Owns the user-started microphone foreground session, notification and renewable partial wake lock. The shared DengarApp session retains the in-memory transcript. Stop cancels restarts and releases the service and lock. The service uses START_NOT_STICKY. |
| [Session](../app/src/main/java/app/dengar/voice/Session.java) | A Java state machine on the main thread. Owns turn identity, revisions, pending jobs, ordered rows and failure handling. A small service interface makes timers and provider events reproducible in tests. |
| [PhoneServices](../app/src/main/java/app/dengar/voice/PhoneServices.java) | Maps Android callbacks to plain events, controls one recognizer at a time, and calls the asynchronous local translator. Uses application context. Optional SoftVoice input on Android 13 and later. No audio files or custom network client. |
| [Screen](../app/src/main/java/app/dengar/voice/Screen.java) | Keeps controls visible, displays current state and folds each original under its translation. A finished row can be copied immediately. Bulk copy and clear become available after stopping. |
| [Resources](../app/src/main/res) | Native Android layouts, English messages, icons, app theme and the official Google Translate attribution graphic. |

### Language switching

The microphone always requests Indonesian. A tap or horizontal swipe changes the output language independently of the current speech turn. Each target has a reusable ML Kit translator and a separate download state. Only the first use of a target with speech or transcript rows requests a model. Speech can continue while a newly selected model loads. A failed download has a retry button. A switch with no history while idle changes only the selection.

Each line stores its English, Hindi and Urdu outputs separately in memory. The selected tab fills in missing history newest first, with two outstanding catch-up requests at most. Final live speech skips that queue. Responses are assigned to the original line and language even if a different tab is open. Source order and confirmed repeats stay intact. Draft previews are retained for display only within the same turn and language. Urdu results use right-to-left text with right alignment.

The standalone Indonesian greeting “apa kabar” is handled by one explicit idiom correction in all three languages. The card and timing report identify phrasebook output. This rule never applies to longer sentences. ML Kit uses English as an intermediate language for other non-English pairs.

### Timing and correctness

The durations below are timers set in the code. Actual response times still need measurement.

- The app checks permission, microphone hardware and service availability before setup and each turn. Model preparation has a 90-second deadline and can be cancelled. A stale result cannot open the mic. The recognizer runs only when the activity has resumed following an explicit start.
- The speech service chooses acoustic boundaries, silence detection, buffering and noise handling. Dengar asks for free-form Indonesian and the top hypothesis. It avoids forcing silence extras that vary by engine. In Soft voice mode, AudioRecord captures 16 kHz mono PCM16 in 20 ms frames. A smooth nonlinear gain curve raises quiet signals and limits peaks. A pipe supplies the recognizer without saving samples. The provider still chooses utterance boundaries. Standard mode delegates capture to Android. Long hesitations may divide a sentence. The next phrase can be missed before **Listening** returns.
- A partial replaces the entire current phrase. The previous readable translation stays marked Draft while an update is pending. Held text never enters the copy or final result. A 240 ms window coalesces changes. One preview at a time is tracked per turn. While it is pending the latest source wins. A three-second timeout releases the preview slot. A stale callback cannot overwrite a later draft, a final or a new turn. Preview failure leaves the source available through Show original while waiting for final speech.
- Only a nonempty Android `onResults` can confirm a row. Silence, interruptions and timeouts keep the last provisional row as Unconfirmed, excluded from final copies. A fresh translation of the entire utterance preserves within-phrase context. Dengar reserves the row before translation, so fast results cannot leapfrog earlier speech. No earlier source is prepended to a new phrase. This avoids duplicating previous words, at the cost of cross-sentence context, names and pronoun resolution. Genuine repeats stay in the transcript.
- A score under 0.45, when the recognizer supplies one, adds **Check wording**. This caution threshold has no probability calibration. Missing confidence carries no quality claim. Finality describes the provider event. Even final words and translations can be wrong. Confirmed low-score lines remain copyable.
- A failed or 15-second overdue final translation shows **Retry translation**. Retry checks the model again and updates the same line. Attempt IDs reject late completions. There is no automatic upload to a fallback service. Clearing invalidates pending work. SDK operations already running may still finish.
- After a final event, the listener is invalidated, its recognizer destroyed and the next turn scheduled in 250 ms. Translation does not block it. The service may add startup delay and audible beeps. This is a succession of short requests. [Android explicitly cautions against continuous recognition](https://developer.android.com/reference/android/speech/SpeechRecognizer).
- If the provider fails to start in ten seconds, the app stops. A ready recorder with no speech has a 15-second watchdog. Silence and no-match callbacks retry without a count limit. Ordinary handoffs wait 250 ms. Rapid failures back off in 600 ms steps up to three seconds. Stop invalidates pending restarts. A busy service gets one retry after one second per successful utterance. Audio, permission, network, unsupported language, throttling and service errors stop the loop with guidance.
- An utterance with speech has a 45-second safety limit, then the app asks the service to finish. End of speech and manual stop wait up to six seconds for a final event. Stop in setup, startup or the restart gap cancels immediately. User stop never starts another turn. Pausing the activity leaves recording and translation running. Rotation retains final rows and pending final translations. Process recreation starts empty.
- The foreground session keeps the screen awake and has no fixed phrase cutoff. The in-memory list grows until cleared. No transcript database, account, audio archive or server credentials.

## Evaluated options

Pricing is a reference for planning, in USD under the linked list prices. Check terms before enabling a cloud service. The APK uses only the first speech and first translation choices below.

### Speech recognition

| Approach | Streaming, quality and latency | Processing, limits and costs |
|---|---|---|
| **Android default SpeechRecognizer** | [Partial callbacks](https://developer.android.com/reference/android/speech/RecognitionListener) may arrive zero or many times. Results may change until the service ends a phrase. Network delay, noise, Indonesian support and accent handling depend on the provider. | [System service](https://developer.android.com/reference/android/speech/SpeechRecognizer) can send audio off-device. No developer API key or metered cloud contract for Dengar. No promised free minute allowance, service uptime or unlimited requests. Data charges and provider throttling remain possible. |
| Strict Android on-device recognition | On API 31+ use `isOnDeviceRecognitionAvailable` and `createOnDeviceSpeechRecognizer`. Check Indonesian support on the actual device, optionally via `checkRecognitionSupport` on API 33+. Availability of a local service does not establish installation of Indonesian. Partial callbacks still vary. | Local audio processing avoids recognition network trips when supported. Depends on OEM, installed packs and hardware. No paid API key. A future strict mode should fail closed when the local Indonesian model is missing. See [Android’s reference](https://developer.android.com/reference/android/speech/SpeechRecognizer). |
| Multilingual Whisper through whisper.cpp | [Indonesian is a supported language token](https://github.com/openai/whisper/blob/main/whisper/tokenizer.py). [Android example](https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android) and [stream example](https://github.com/ggml-org/whisper.cpp/tree/master/examples/stream) illustrate local inference over successive windows. Would require voice detection, overlap reconciliation and stable prefix rules. Use transcription for the Indonesian side. | No per-minute service fee. Requires model distribution, native code, storage, RAM, battery and device benchmarks. Small models may miss accents and noise. Larger models can lag on a phone. |
| Google Cloud Speech-to-Text | [Bidirectional gRPC](https://docs.cloud.google.com/speech-to-text/docs/v1/speech-to-text-requests) provides interim and final results. [V1 supports id-ID](https://docs.cloud.google.com/speech-to-text/docs/v1/speech-to-text-supported-languages). More control over long streams but still needs restart logic around the [roughly five-minute V1 stream limit](https://docs.cloud.google.com/speech-to-text/docs/v1/quotas). Quality requires the same Indonesian trial. | Remote audio, internet, [project, billing, API enablement and authentication](https://docs.cloud.google.com/speech-to-text/docs/setup). [V1 Standard without data logging](https://cloud.google.com/speech-to-text/pricing) lists 60 free minutes per account monthly then $0.024/min. V2 standard starts at $0.016/min. Do not assume the V1 allowance applies to V2. Would require a trusted backend, abuse controls and spending limits. |

### Translation

| Approach | Live behavior and quality | Processing, limits and costs |
|---|---|---|
| **Google ML Kit Translation** | [Indonesian, English, Hindi and Urdu supported](https://developers.google.com/ml-kit/language/translation/translation-language-support). One asynchronous result per text string. The app resubmits revisions. [Google positions this model for casual translation](https://developers.google.com/ml-kit/language/translation). Slang, domain terms and incomplete sentences need review. | [Free mobile SDK](https://developers.google.com/ml-kit/guides) with no published per-character meter. [On-demand model](https://developers.google.com/ml-kit/language/translation/android) around 30 MB, local inference, model updates and [SDK telemetry](https://developers.google.com/ml-kit/terms). No Cloud project setup. The app follows the [ML Kit attribution guidance](https://developers.google.com/ml-kit/language/translation/translation-terms) using the [official Google badge](https://docs.cloud.google.com/translate/attribution). |
| Google Cloud Translation NMT | Remote text requests per revision or final. Useful to compare when local quality is insufficient. The network adds round trips. Retrying or retranslating overlapping hypotheses consumes characters again. | Text leaves the device. [Billing and project setup](https://docs.cloud.google.com/translate/docs/setup) and authenticated backend needed. [Pricing](https://cloud.google.com/translate/pricing) gives the first 500,000 input characters per month via a $10 credit for default NMT, then $20 per million. Free credit does not stop further charges. |

## Next steps

1. Run the [device protocol](Validation.md) with the intended phone, common speakers and realistic noise. Establish whether the provider actually supplies useful drafts.
2. If remote speech processing is unacceptable, require a verified local Indonesian recognizer or benchmark multilingual Whisper on that hardware before using sensitive content.
3. If restart gaps lose words in normal conversation, compare a local buffered pipeline or a budget-controlled streaming backend. Validate endpointing and overlap with the same phrase set before changing architectures.
4. If proper names or informal Indonesian cause material errors, evaluate the same confirmed source strings with another translator under an explicit text-sharing and cost decision.
