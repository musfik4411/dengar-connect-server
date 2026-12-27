package app.dengar.voice;

import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.speech.RecognizerIntent;
import android.util.Base64;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;

@android.annotation.TargetApi(33)
final class CallAudio {
    private final ParcelFileDescriptor[] pipe;
    private final ArrayBlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(6);
    private final Thread writer;
    private volatile boolean closed;
    CallAudio(Intent request) throws IOException {
        pipe = ParcelFileDescriptor.createPipe();
        request.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000);
        writer = new Thread(() -> {
            try (var out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                while (!closed) out.write(frames.take());
            } catch (IOException | InterruptedException ignored) { }
        }, "Dengar call PCM");
        writer.start();
    }
    void frame(String pcm) {
        if (!closed && pcm.length() <= 32768) {
            byte[] data = Base64.decode(pcm, Base64.DEFAULT);
            if (!frames.offer(data)) { frames.poll(); frames.offer(data); }
        }
    }
    void close() {
        closed = true;
        writer.interrupt();
        frames.clear();
        for (var end : pipe) try { end.close(); } catch (IOException ignored) {}
    }
}
