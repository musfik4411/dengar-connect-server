# Dengar Connect on Render

Render's free service sleeps after inactivity and can take about a minute to start. Its free limits and pricing can change. See https://render.com/docs/free. The running service needs no laptop. Free service restarts discard pending invitations. Existing direct calls can continue, but a new invitation is needed if signaling was interrupted.

## Deployment

Create a private Git repository containing this project, or use the small server-only bundle prepared in dist. Do not include .build, .signing, APK signing keys, transcripts, setup links or credentials. Connect the repository in Render and create a Node web service with the Free instance type.

Set the build command to `node --version`, the start command to `node connect/server.mjs --render`, and `NODE_VERSION` to `22`. Create `DENGAR_SETUP_KEY` as a 48-character lowercase hexadecimal random value. Do not use an example value. A local Node command generates a suitable key:

```powershell
node -e "process.stdout.write(require('crypto').randomBytes(24).toString('hex'))"
```

Enter that value in Render's environment settings and keep it private. Never commit it to Git or share it with the guest. Anyone with it can create invitations. The setup key remains the same across Render restarts until you rotate it. Changing it requires updating the phone pairing.

After deployment, pair the Android application under Connect → Server settings using the Render service address, a hash, and the private setup key. For example, the format is `https://YOUR-SERVICE.onrender.com#YOUR-48-CHARACTER-KEY`. Do not send this setup value to the guest. Send only a single-use invitation from the app's Share link button.

Render stores pending call setup in temporary memory. An invitation can be lost on restart or sleep. Invitations expire after ten minutes, and active video and audio are peer-to-peer. The signaling service receives temporary connection information, not the media stream or caption messages. Direct peer connections expose network addresses to each participant and can fail on restrictive networks because no relay is provided.

The phone speech provider may process audio online. Translation is performed on the phone using downloaded ML Kit models. Call text remains in temporary application memory. Render can log HTTP request metadata under its own service settings. No transcript or media payload is intentionally logged by Dengar's server.

Test a call after deployment. Put the free service to sleep and create another invitation to verify the wake-up wait. Test both speakers, English support, language toggle and reconnection. A free service may be suspended after reaching included limits, and a paid plan or payment method can create charges. Review usage in your own Render account.
