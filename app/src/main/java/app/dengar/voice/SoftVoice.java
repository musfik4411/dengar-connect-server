package app.dengar.voice;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.ParcelFileDescriptor;
import android.speech.RecognizerIntent;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.IOException;
import java.util.Arrays;

/** Sends 20 ms frames to a compatible Android 13+ recognition service. */
@android.annotation.TargetApi(33)
final class SoftVoice {
    private static final int RATE = 16000;
    private final ParcelFileDescriptor[] pipe;
    private volatile boolean stopped;
    volatile boolean playing;
    private final Runnable unavailable;
    private final AudioRecord microphone;
    private android.media.audiofx.AcousticEchoCanceler canceler;

    synchronized void echoControl(boolean enabled) {
        try {
            if (enabled && canceler == null && android.media.audiofx.AcousticEchoCanceler.isAvailable())
                canceler = android.media.audiofx.AcousticEchoCanceler.create(microphone.getAudioSessionId());
            if (canceler != null) {
                if (enabled) canceler.setEnabled(true);
                else canceler.release();
            }
        } catch (RuntimeException unsupported) {
            // Some providers own the audio processing chain.
        } finally {
            if (!enabled) canceler = null;
        }
    }

    @SuppressLint("MissingPermission") // Checked immediately before each listen in Session.
    SoftVoice(Intent request, boolean duplex, Runnable unavailable) throws IOException {
        this.unavailable = unavailable;
        int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) throw new IOException("Unsupported recording format");
        microphone = new AudioRecord(duplex ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(6400, minimum * 2));
        try {
            if (duplex) echoControl(true);
            microphone.startRecording();
            if (microphone.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IOException("Mic unavailable");
            pipe = ParcelFileDescriptor.createPipe();
        } catch (IOException | RuntimeException e) {
            echoControl(false);
            microphone.release();
            throw e;
        }
        request.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE);
        new Thread(this::feed, "Dengar voice").start();
    }

    // Smooth soft-knee curve. Gain approaches 3 at low levels and unity at full scale.
    static short amplify(short input) {
        int value = input;
        return (short) (value * 3.0 / (1.0 + 2.0 * Math.abs(value) / 32768.0));
    }

    private void feed() {
        short[] samples = new short[320];
        byte[] pcm = new byte[640];
        try (ParcelFileDescriptor.AutoCloseOutputStream out =
                     new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
            StructPollfd fd = new StructPollfd();
            fd.fd = pipe[1].getFileDescriptor();
            fd.events = (short) OsConstants.POLLOUT;
            StructPollfd[] poll = {fd};
            while (!stopped) {
                int count = microphone.read(samples, 0, samples.length);
                if (stopped) break;
                if (count <= 0) throw new IOException("Capture failed");
                boolean boostFrame = !playing;
                for (int i = 0; i < count; i++) {
                    short value = boostFrame ? amplify(samples[i]) : samples[i];
                    pcm[2*i] = (byte) value;
                    pcm[2*i+1] = (byte) (value >> 8);
                }
                // Never block indefinitely when a provider ignores EXTRA_AUDIO_SOURCE.
                if (Os.poll(poll, 700) == 0 || (fd.revents & OsConstants.POLLOUT) == 0)
                    throw new IOException("Recognizer did not read audio");
                if (!stopped) out.write(pcm, 0, 2 * count);
            }
        } catch (Exception failure) {
            if (!stopped) unavailable.run();
        } finally {
            Arrays.fill(samples, (short) 0);
            Arrays.fill(pcm, (byte) 0);
            echoControl(false);
            microphone.release();
        }
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        try { microphone.stop(); } catch (IllegalStateException ignored) {}
        try { pipe[0].close(); } catch (IOException ignored) {}
    }
}
