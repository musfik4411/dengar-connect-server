# Dengar Connect · two-person trial

Each completed translated caption has a speaker button that replays that translation locally, including when automatic translated voice is off. Playback uses the device's available voice and the speed in Voice settings. The microphone may be briefly muted during playback to reduce feedback. For Urdu output, the green Hinglish line is produced from a separate Indonesian-to-Hindi translation, so it can arrive later or be unavailable.

## Pair once on a stable Render address

1. Choose **Pair a contact** and privately share the ten-minute pairing link. The guest opens it in their usual browser and taps **Pasangkan**. No media is enabled by pairing.
2. Compare all six displayed characters through a trusted channel. If they differ, abandon the request and pair again. Save a nickname on Android only after a match. The guest bookmarks the root page after pairing, without the link fragment.
3. Open the bookmark in the same browser and keep the page visible. Select **Video call** on Android. This starts the camera and microphone and creates a fresh call with a two-minute answer window. The guest can decline or explicitly answer with camera and mic. Use **Back to contacts** after hanging up. Closed or suspended browsers receive no calls or push notifications.

One contact per server is supported. Android stores the nickname and random mailbox key in private app preferences. The guest stores the key in browser local storage. **Forget** clears this device only. Clearing browser data, switching browser profiles or changing server addresses requires pairing again. The server holds temporary pairing and call data in memory. It checks the mailbox when the guest page polls every four seconds while visible. This generates Render requests, so close the page when finished. No phone address book permission is needed. Pairing does not provide a TURN relay.

## Full screen

Drag the small video to any corner. Captions follow the opposite edge. Tap the small video to swap views or tap empty video to hide captions. The settings gear scales caption text and replay icons together. Reactions stay available after repeated taps. **Voice** opens translated voice and retry controls. **More** includes language, camera and recognition options. **Chat** opens typing without leaving the call.

## Start a call with a one-time invitation

1. Only the temporary PC tunnel requires an awake PC. Stop any standalone listening session. On Android tap **Connect ↗** at the top. If you see only Copy and Clear, finish with the transcript before clearing it to reveal Connect.
2. Tap **Create invitation** and **Share link**. Send this one-use link privately to one trusted person. Come back to Dengar, choose **Preview camera**, grant camera and mic access and tap **Join call**. Leave both screens open. Use headphones for feedback prevention.
3. Your guest opens the complete link including its fragment in a current standalone mobile Chrome or Safari browser. No guest account or installation. Choose **Pratinjau kamera** and allow access, then **Gabung**. She must consent to caption processing. Using an embedded messaging browser can prevent camera access.
4. On the host choose Indonesian to Hindi, English or Urdu. Enable **Send my Hindi as Indonesian** for replies. Your guest selects **Hindi → Indonesia** or **Tanpa teks**. Simultaneous recognition depends on the Android provider. If busy, turn one direction off. Soft voice increases gain only for incoming recognition. High noise and distance can still reduce accuracy.
5. Flip changes your own camera. Ask to flip requires the other participant to accept. Returning to the page attempts to resume playback and reconnect video. Browser suspension can still require a new call.
6. Each side keeps the last 100 chat messages and 100 settled captions in its screen history, with local display times. The recognizer session may retain more transcript in memory until closed. Drafts change in place. Sentence endings are added at recognition boundaries. No synthetic voice is sent.
7. Tap End or Akhiri. Return to the main screen for a fresh invitation. A link has ten minutes for setup, and only the first offer and answer are accepted. If a link was forwarded by mistake, exit and create another.

## Guest translations

A host reply appears in Bahasa Indonesia first. An English translation of the Indonesian line follows under the same message, including in full screen. It can arrive later or be unavailable if the model fails. Only Indonesian is read aloud. If a browser overrides the language, select Show original in its translation menu.

## Check your own words

With both caption directions on, each person's blue outgoing bubble has a mint reading aid underneath. For the host the bubble shows Indonesian and the mint line is the recognized Hindi in Roman letters. For the guest the bubble shows recognized Indonesian and the mint line is the Hindi translation in Roman letters. The host returns that review to the guest over the existing data channel. Reviews are never spoken. If the host reads English or Urdu, a separate Hindi model may download and the guest review can arrive later. Check uncertain wording before relying on it.

## Full-screen captions and translated voice

After the call connects, tap **Full screen** on the video. Use **Fit** to see the entire frame or **Fill** to crop the edges. Scroll the subtitle strip to review earlier captions. Tap the bottom audio status to return to voice settings, or exit with the top left button. Android hides the app toolbar and system bars. Guest browsers without fullscreen support use the available viewport.

Translated voice is off on each new call. Choose the host's listening language before enabling. Tap **Turn on translated voice** and have the guest choose **Setujui suara terjemahan**. Either person can ask first. The requester mutes incoming playback immediately. The other person still hears ordinary speech until they accept. Both directions are enabled while active. Both people must switch off to return to ordinary audio. No original audio is automatically restored on a speech failure. If either voice fails, check installed voices, media volume and the browser’s audio settings, then tap Retry. If necessary rejoin using a fresh link.

Original microphone tracks still travel between the two devices for recognition. Muting the player is not a privacy boundary. Android speech recognition and both text-to-speech engines can use online services. Each device reads its incoming translations locally, using Android text-to-speech on the host and browser speech synthesis in Indonesian on the guest. Browser voices, autoplay policies and simultaneous recognition support vary. No live voice cloning. Recognition endpoints, translation and speech synthesis introduce a delay. Settled captions marked uncertain can be spoken after an extra 500 ms, but changing drafts are skipped.

The mic pauses during local speech playback plus a short echo tail. Check the headphones option only while wearing headphones to talk over playback. Manual mic mute takes precedence. Keep both screens open. To test, confirm ordinary call audio first, enable translation together, speak one sentence in each direction and compare captions, spoken language, mic state and timing. Check both exit controls and verify speech returns only after both opt out.

## Pair or restart

This prototype uses a temporary [Cloudflare Quick Tunnel](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/trycloudflare/) and Node.js instead of a hosted database. No billing account, paid API or metered TURN relay is configured. Internet and mobile data costs may apply. Browser compatibility and the network path determine whether calls connect. There is no uptime guarantee.

The supplied workspace already has Node.js and a verified cloudflared executable. For a fresh setup on Windows use Node 24 and the official Windows amd64 cloudflared executable in the project’s .build directory. No npm packages needed. From PowerShell at the project root run:

    node --test connect/test.mjs
    .\connect\Start-Connect.ps1

The startup script runs the server for at most four hours. Keep the script open. Press Enter to end its server early. Each restart creates a new HTTPS address and private pairing value in .build/connect-host.txt. Transfer this value privately into **Connect → PC link settings → Pair** on your own phone. Never send it to the guest. Use only the invitation from **Share link** for her. No server secret is embedded in the APK. Old invitations and saved setup links stop working when the tunnel restarts. Check for an existing server on port 47831 if startup fails.

## Processing and limitations

The signaling service is bound to loopback. Cloudflare forwards HTTPS requests for the public guest page and invitation exchange. It terminates HTTPS and can process connection setup data. Access to a room is by possession of the invitation. Server memory holds connection descriptions and random tokens for up to ten minutes of validity, with expired entries removed on subsequent requests or shutdown. The private pairing value remains in local PC storage and the Android app’s private preferences. The service does not log or store call video, voice or caption content. Invitations may be retained by your messaging app or browser history.

WebRTC transports encrypted media and messages between peers. The direct connection can expose IP addresses to each other. Cloudflare STUN assists with network discovery. There is no relay fallback. If a direct route fails, try another network. Keep the app in front. Background, lock and incoming calls may interrupt this mode. The normal translator's background service is separate.

Android WebView requests camera and mic for preview or a paired video call. MODIFY_AUDIO_SETTINGS is needed for Chromium communication audio routing. On Android 13+ Web Audio extracts the selected media stream, resamples it to 16 kHz mono PCM and sends it through a bounded pipe to Android speech recognition. Providers may ignore external audio or reject it, and may send audio to their servers. Support varies. ML Kit prepares models and translates locally. Use Captions off if recognition is unreliable. No paid fallback. The guest page does not send raw audio through the signaling endpoint.

Verify live video and sound both ways, mic mute, camera off, captions in each direction, draft changes, corrected final text, typed messages and hangup. Use “Saya ingin minum air” for Indonesian and “मुझे पानी चाहिए” for Hindi. Check a muted host with headphones to verify incoming-track isolation. Test Wi-Fi and mobile networks separately. A successful invitation exchange alone does not verify real media or transcription.
