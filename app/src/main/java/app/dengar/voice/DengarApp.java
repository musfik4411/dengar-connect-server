package app.dengar.voice;

import android.app.Application;
import java.util.function.Supplier;

/** Shared by activity and service on the main thread. No activity context retained. */
public final class DengarApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        LocalWords.load(this);
    }
    private Session session;
    boolean starting;
    MicService owner;

    Session session(Supplier<Session.Services> create) {
        if (session == null) session = new Session(create.get());
        return session;
    }
}
