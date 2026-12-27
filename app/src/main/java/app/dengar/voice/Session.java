package app.dengar.voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.EnumMap;
import java.util.Locale;
import java.util.function.Consumer;

/** All events, including timers and SDK responses, arrive on the main thread. */
final class Session {
    interface Services {
        Issue availability();
        long now();
        default boolean boost() { return false; }
        default boolean fallback() { return false; }
        default void setBoost(boolean on) {}
        void prepare(Target target, Consumer<Boolean> callback);
        void listen(Target target, Speech callback);
        void read(Target language, String text, Consumer<Boolean> done);
        void silence();
        default void readMode(boolean enabled) {}
        void finishListening();
        void releaseRecognizer();
        void translate(Target target, String source, Consumer<String> callback); // null = failure
        void later(int delayMs, Runnable task);
        void close();
    }

    interface Speech {
        void ready();
        void beginning();
        void partial(String text);
        void end();
        void result(String text, float confidence);
        void error(Issue issue);
    }

    enum Phase { IDLE, SETUP, STARTING, LISTENING, PROCESSING, GAP, STOPPING }
    enum Issue {
        NONE, PERMISSION, SERVICE, LANGUAGE, NETWORK, AUDIO, BUSY, LIMIT,
        SILENCE, UNCLEAR, MODEL, TIMEOUT, INTERRUPTED
    }
    enum Copy { TRANSLATION, INDONESIAN, BOTH }
    enum Target {
        ENGLISH("en"), HINDI("hi"), URDU("ur"), INDONESIAN("id");
        String voice() { return this == INDONESIAN ? "hi-IN" : "id-ID"; }
        final String tag;
        Target(String tag) { this.tag = tag; }
    }
    enum Model { UNKNOWN, LOADING, READY, FAILED }

    static final class Output {
        String text;
        String held;
        boolean failed, working, retried, phrase;
        long translateMs = -1, afterEndMs = -1;
        int attempt;
    }

    static final class Line {
        final String source;
        final boolean check;
        boolean unconfirmed, settling;
        List<String> playback = Collections.emptyList();
        private final EnumMap<Target, Output> outputs = new EnumMap<>(Target.class);
        private long end = -1;
        private Target liveTarget;

        Output output(Target target) {
            return outputs.computeIfAbsent(target, t -> new Output());
        }

        void retainPreview(Line previous) {
            if (previous == null) return;
            for (Target language : previous.outputs.keySet()) {
                Output old = previous.output(language);
                output(language).held = old.text != null ? old.text : old.held;
            }
        }

        Line(String source, boolean check) {
            this.source = source;
            this.check = check;
        }
    }

    private static final int PREVIEW_MS = 240;
    private static final int FINISH_MS = 6000;
    private final Services services;
    private ArrayList<Line> other = new ArrayList<>();
    private ArrayList<Line> history = new ArrayList<>();
    List<Line> lines = Collections.unmodifiableList(history);
    private Runnable observer;
    private Runnable monitor;
    void monitor(Runnable callback) { monitor = callback; }
    void serviceFailed() { reset(Issue.SERVICE); }
    private boolean closed;
    private Target target = Target.ENGLISH;
    private final EnumMap<Target, Model> models = new EnumMap<>(Target.class);
    private final EnumMap<Target, Object> loads = new EnumMap<>(Target.class);
    private int deadline;
    private int misses;
    private int busyRetries;
    private Turn turn;
    private Phase phase = Phase.IDLE;
    private Issue issue = Issue.NONE;
    private Line draft;

    Session(Services services) { this.services = services; }

    void observe(Runnable observer) { this.observer = observer; }
    private void changed() {
        if (monitor != null) monitor.run();
        if (observer != null) observer.run();
    }
    boolean active() { return phase != Phase.IDLE; }
    Phase phase() { return phase; }
    Issue issue() { return issue; }
    Line draft() { return draft; }

    boolean boost() { return services.boost(); }
    boolean fallback() { return services.fallback(); }
    void toggleBoost() {
        if (!active()) {
            services.setBoost(!boost());
            changed();
        }
    }

    Target target() { return target; }
    Model model() { return models.getOrDefault(target, Model.UNKNOWN); }
    Output output(Line line) { return line.output(target); }

    private Target previous = Target.ENGLISH;
    boolean hindiVoice() { return target == Target.INDONESIAN; }

    void switchVoice() {
        if (closed || phase == Phase.STOPPING) return;
        cancelRead();
        boolean resume = active();
        keepDraft();
        releaseTurn();
        if (!hindiVoice()) previous = target;
        target = hindiVoice() ? previous : Target.INDONESIAN;
        ArrayList<Line> saved = history;
        history = other;
        other = saved;
        lines = Collections.unmodifiableList(history);
        issue = Issue.NONE;
        misses = busyRetries = 0;
        if (resume) phase = Phase.SETUP;
        if (resume || !history.isEmpty()) ensureModel();
        else changed();
    }

    void select(Target language) {
        if (hindiVoice() || language == Target.INDONESIAN) return;
        if (closed || target == language) return;
        cancelRead();
        target = language;
        if (issue == Issue.MODEL) issue = Issue.NONE;
        if (turn != null) turn.inFlight = null;
        if (active() || !history.isEmpty()) ensureModel();
        else changed();
    }

    private void ensureModel() {
        if (model() == Model.READY) {
            useModel();
        } else if (model() == Model.LOADING) {
            changed();
        } else {
            Target requested = target;
            Object ticket = new Object();
            loads.put(requested, ticket);
            models.put(requested, Model.LOADING);
            changed();
            services.later(90_000, () -> modelLoaded(requested, ticket, false));
            services.prepare(requested, ok -> modelLoaded(requested, ticket, ok));
        }
    }

    private void modelLoaded(Target language, Object ticket, boolean ok) {
        if (closed || loads.get(language) != ticket) return;
        loads.remove(language);
        models.put(language, ok ? Model.READY : Model.FAILED);
        if (target != language) return;
        if (ok) useModel();
        else if (phase == Phase.SETUP) reset(Issue.MODEL);
        else changed();
    }

    private void useModel() {
        if (phase == Phase.SETUP) openTurn();
        if (turn != null) turn.schedulePreview();
        fillHistory();
        changed();
    }

    void retryModel() {
        if (model() == Model.FAILED) ensureModel();
    }

    void start() {
        if (active() || closed) return;
        Issue problem = services.availability();
        if (problem != Issue.NONE) {
            reset(problem);
            return;
        }
        misses = busyRetries = 0;
        issue = Issue.NONE;
        phase = Phase.SETUP;
        ensureModel();
    }

    private void openTurn() {
        Issue problem = services.availability();
        if (problem != Issue.NONE) {
            reset(problem);
            return;
        }
        phase = Phase.STARTING;
        turn = new Turn();
        timeout(10_000, () -> reset(Issue.TIMEOUT));
        changed();
        services.listen(target, turn);
    }

    void stop() {
        if (!active() || phase == Phase.STOPPING) return;
        cancelRead();
        if (turn == null || phase == Phase.STARTING) {
            reset(Issue.NONE);
            return;
        }
        boolean requestEnd = phase == Phase.LISTENING;
        phase = Phase.STOPPING;
        timeout(FINISH_MS, () -> reset(Issue.TIMEOUT));
        changed();
        if (requestEnd) services.finishListening();
    }

    void interrupt() { if (active()) reset(Issue.INTERRUPTED); }
    void denied() { reset(Issue.PERMISSION); }
    void permissionRestored() { if (issue == Issue.PERMISSION) reset(Issue.NONE); }

    void clear() {
        draft = null;
        history.clear();
        reset(Issue.NONE);
    }

    void close() {
        observer = null;
        closed = true;
        clear();
        services.close();
    }

    private void keepDraft() {
        if (draft == null || closed) return;
        if (feedback(draft.source)) { draft = null; return; }
        Line saved = draft;
        draft = null;
        saved.unconfirmed = true;
        history.add(saved);
        Output out = output(saved);
        if (model() == Model.READY && out.text == null && !out.failed)
            translateFinal(saved, target);
    }

    private void reset(Issue reason) {
        cancelRead();
        keepDraft();
        if (phase == Phase.SETUP) {
            loads.remove(target);
            models.remove(target);
        }
        releaseTurn();
        phase = Phase.IDLE;
        issue = reason;
        changed();
    }

    private void releaseTurn() {
        ++deadline;
        draft = null;
        if (turn != null) {
            turn = null; // invalidate even synchronous callbacks from cancel/destroy
            services.releaseRecognizer();
        }
    }

    private void timeout(int ms, Runnable action) {
        int ticket = ++deadline;
        services.later(ms, () -> {
            if (deadline == ticket) action.run();
        });
    }

    private boolean aloud, voiceError;
    private final java.util.ArrayDeque<Line> readings = new java.util.ArrayDeque<>();
    private Line playing;
    private String echo = "";
    private boolean queuedPlayback;
    private long echoUntil;

    boolean aloud() { return aloud; }
    boolean voiceError() { return voiceError; }
    boolean speaking() { return playing != null; }

    void toggleRead() {
        aloud = !aloud;
        services.readMode(aloud);
        voiceError = false;
        cancelRead();
        changed();
    }

    private void cancelRead() {
        readings.clear();
        if (playing != null) {
            playing = null;
            echoUntil = services.now() + 900;
            services.silence();
        }
    }

    private String fingerprint(String text) {
        String words = text.toLowerCase(Locale.ROOT).replaceAll("[\\p{P}\\s]+", " ").trim();
        if (target == Target.ENGLISH) {
            String reduced = words.replaceAll("\\b(?:a|an|the)\\b", "").trim().replaceAll(" +", " ");
            if (!reduced.isEmpty()) words = reduced;
        }
        return words;
    }

    private boolean speakerActive() {
        return playing != null || services.now() < echoUntil;
    }

    private boolean feedback(String text) {
        if (echo.isEmpty() || !(speakerActive() || (turn != null && turn.overlap))) return false;
        String heard = fingerprint(text);
        if (heard.isEmpty()) return false;
        // Partial recognition can start midway through playback or omit an article.
        // Match whole words only. Additional user words must survive.
        return echo.equals(heard) || (" " + echo + " ").contains(" " + heard + " ");
    }

    // Compare the translated result too. A provider can transcribe speaker audio
    // phonetically, then translate it back into almost the same sentence.
    private boolean resemblesPlayback(String candidate, String spoken) {
        if (candidate.isEmpty() || spoken.isEmpty()) return false;
        if ((" " + spoken + " ").contains(" " + candidate + " ")) return true;
        if (Math.min(candidate.length(), spoken.length()) < 6) return false;
        java.util.HashMap<String, Integer> pairs = new java.util.HashMap<>();
        for (int i = 1; i < spoken.length(); i++)
            pairs.merge(spoken.substring(i - 1, i + 1), 1, Integer::sum);
        int matches = 0;
        for (int i = 1; i < candidate.length(); i++) {
            String pair = candidate.substring(i - 1, i + 1);
            int remaining = pairs.getOrDefault(pair, 0);
            if (remaining > 0) {
                matches++;
                pairs.put(pair, remaining - 1);
            }
        }
        return 2 * matches >= 0.82 * (candidate.length() + spoken.length() - 2);
    }

    private void enqueue(Line line) {
        if (turn != null && turn.overlap) {
            turn.rememberSpeaker();
            // A reading captured during playback cannot trigger another generation.
            if (turn.heardQueuedPlayback) return;
            line.playback = new ArrayList<>(turn.speakers);
        }
        readings.add(line);
    }

    private boolean likelyEcho(Line line, String translation) {
        if (line.playback.isEmpty()) return false;
        String source = fingerprint(line.source);
        String translated = fingerprint(translation);
        for (String spoken : line.playback)
            if (resemblesPlayback(source, spoken) || resemblesPlayback(translated, spoken)) return true;
        return false;
    }

    // Playback has its own queue and watchdog. Never replace a recognizer deadline.
    private void pump() {
        if (playing != null || !aloud || !active()) return;
        while (!readings.isEmpty()) {
            Line line = readings.peek();
            if (line.settling) return;
            Output result = output(line);
            if (!result.failed && result.text == null) return;
            readings.remove();
            if (result.failed || likelyEcho(line, result.text)) continue;
            playing = line;
            if (turn != null && turn.started && turn.endedAt < 0) turn.overlap = true;
            queuedPlayback = !line.playback.isEmpty();
            echo = fingerprint(result.text);
            if (turn != null) turn.rememberSpeaker();
            services.later(60000, () -> finishRead(line, false));
            services.read(target, result.text, ok -> finishRead(line, ok));
            changed();
            return;
        }
    }

    private void finishRead(Line line, boolean ok) {
        if (playing != line) return;
        playing = null;
        echoUntil = services.now() + 900;
        services.silence();
        if (!ok) {
            voiceError = true;
            aloud = false;
            services.readMode(false);
            readings.clear();
        }
        pump();
        changed();
    }

    boolean singleUtterance;
    private void next(int ms, Issue message) {
        if (singleUtterance && message != Issue.BUSY) {
            reset(message);
            return;
        }
        // Some providers end every phrase with NO_MATCH despite useful partials.
        // Queue only the frozen row, never a held translation from an earlier revision.
        if (aloud && turn != null && draft != null && model() == Model.READY &&
                (message == Issue.UNCLEAR || message == Issue.SILENCE) && !feedback(draft.source)) {
            Line saved = draft;
            saved.settling = true;
            enqueue(saved);
            services.later(800, () -> {
                saved.settling = false;
                pump();
            });
        }
        keepDraft();
        releaseTurn();
        phase = Phase.GAP;
        issue = message;
        timeout(ms, this::openTurn);
        changed();
    }

    private static String clean(String text) {
        return text == null ? "" : text.trim().replaceAll("\\s+", " ");
    }

    /** One listener per utterance. Never reuse a listener after restarting recognition. */
    private final class Turn implements Speech {
        // Keep overlap sticky through late results, including NO_MATCH with a draft.
        // Audio can be transcribed into a different language, so text equality alone is unsafe.
        boolean overlap, heardQueuedPlayback;
        final ArrayList<String> speakers = new ArrayList<>();
        Turn() { if (speakerActive()) rememberSpeaker(); }
        void rememberSpeaker() {
            heardQueuedPlayback |= queuedPlayback;
            if (!echo.isEmpty() && !speakers.contains(echo)) speakers.add(echo);
        }
        boolean started;
        boolean scheduled;
        Object inFlight;
        long endedAt = -1;
        final long openedAt = services.now();

        @Override public void ready() {
            if (turn != this || phase != Phase.STARTING) return;
            phase = Phase.LISTENING;
            issue = Issue.NONE;
            // Some providers never signal an endpoint or even a start of speech.
            timeout(15_000, () -> error(Issue.SILENCE));
            changed();
        }

        @Override public void beginning() {
            if (turn != this || started) return;
            ready();
            if (phase != Phase.LISTENING) return;
            overlap |= speakerActive();
            started = true;
            issue = Issue.NONE;
            timeout(45_000, () -> {
                processing();
                services.finishListening();
            });
            changed();
        }

        @Override public void partial(String raw) {
            if (turn != this || phase == Phase.STOPPING) return;
            String text = clean(raw);
            // A provider may deliver text without a speech-start event. If that
            // capture window included the speaker, its origin cannot be verified.
            overlap |= speakerActive() || (!started && openedAt < echoUntil);
            if (feedback(text)) {
                if (draft != null && fingerprint(text).startsWith(fingerprint(draft.source))) {
                    draft = null;
                    changed();
                }
                return;
            }
            if (text.isEmpty()) {
                // Empty partials often arrive between revisions. Only a terminal
                // callback discards a readable draft.
                return;
            }
            beginning();
            if (draft != null && text.equals(draft.source)) return;
            Line revision = new Line(text, false);
            revision.retainPreview(draft);
            draft = revision;
            changed();
            schedulePreview();
        }

        // Throttle instead of resetting a debounce timer on every new word.
        private void schedulePreview() {
            if (scheduled || inFlight != null || draft == null || model() != Model.READY
                    || output(draft).text != null || output(draft).failed) return;
            scheduled = true;
            services.later(PREVIEW_MS, () -> {
                if (turn != this) return;
                scheduled = false;
                if (draft == null || phase == Phase.STOPPING || model() != Model.READY
                        || output(draft).text != null || output(draft).failed) return;
                Line input = draft;
                Target language = target;
                if (phrasebook(input, language)) return;
                Object request = new Object();
                inFlight = request;
                services.later(3000, () -> previewDone(request, input, language, null));
                services.translate(language, input.source, text -> previewDone(request, input, language, text));
            });
        }

        private void previewDone(Object request, Line input, Target language, String text) {
            if (turn != this || inFlight != request) return;
            inFlight = null;
            if (draft != input || language != target) {
                schedulePreview();
                return;
            }
            Output out = input.output(language);
            String value = clean(text);
            out.failed = value.isEmpty();
            out.text = out.failed ? null : value;
            changed();
        }

        @Override public void end() {
            overlap |= speakerActive();
            if (turn == this && endedAt < 0) endedAt = services.now();
            processing();
        }

        private void processing() {
            if (turn != this || phase == Phase.STOPPING || phase == Phase.PROCESSING) return;
            phase = Phase.PROCESSING;
            timeout(FINISH_MS, () -> error(started ? Issue.UNCLEAR : Issue.SILENCE));
            changed();
        }

        @Override public void result(String raw, float confidence) {
            if (turn != this) return;
            String text = clean(raw);
            if (text.isEmpty()) {
                error(Issue.UNCLEAR);
                return;
            }
            // A provider may deliver text without a speech-start event. If that
            // capture window included the speaker, its origin cannot be verified.
            overlap |= speakerActive() || (!started && openedAt < echoUntil);
            if (feedback(text)) {
                draft = null;
                if (phase == Phase.STOPPING) reset(Issue.NONE);
                else next(250, Issue.NONE);
                return;
            }
            // Only this callback can append a row. Never promote preview translations.
            Line line = new Line(text, confidence >= 0 && confidence < 0.45f);
            line.retainPreview(draft);
            draft = null;
            line.end = endedAt;
            if (model() == Model.READY) line.liveTarget = target;
            history.add(line);
            misses = busyRetries = 0;
            if (phase == Phase.STOPPING) reset(Issue.NONE);
            else {
                if (aloud && model() == Model.READY) enqueue(line);
                next(250, Issue.NONE);
            }
            if (model() == Model.READY) translateFinal(line, target);
        }

        @Override public void error(Issue reason) {
            if (turn != this) return;
            if (phase == Phase.STOPPING) {
                reset(reason == Issue.SILENCE && draft == null ? Issue.NONE : reason);
            } else if (reason == Issue.SILENCE || reason == Issue.UNCLEAR) {
                // Ordinary pauses get a short handoff. Back off only when the
                // provider repeatedly rejects requests almost immediately.
                busyRetries = 0;
                misses = services.now() - openedAt < 1000 ? Math.min(5, misses + 1) : 0;
                next(misses == 0 ? 250 : misses * 600, reason);
            } else if (reason == Issue.BUSY && busyRetries++ == 0) {
                next(1000, reason);
            } else {
                reset(reason);
            }
        }
    }

    // Keep at most two catch-up translations in progress per target. New speech
    // is dispatched immediately, even while an older transcript is filling in.
    private void fillHistory() {
        int room = 2;
        for (Line line : history) if (output(line).working) room--;
        for (int i = history.size() - 1; i >= 0 && room > 0; i--) {
            Line line = history.get(i);
            Output out = output(line);
            if (out.working || out.failed || out.text != null) continue;
            translateFinal(line, target);
            if (out.working) room--;
        }
    }

    private boolean phrasebook(Line line, Target language) {
        Output out = line.output(language);
        // The device model mistranslates the standalone greeting literally.
        // This narrow idiom correction is identified separately in the UI.
        if (language != Target.INDONESIAN && line.source.toLowerCase(Locale.ROOT).matches("apa kabar[?!.]*")) {
            out.phrase = true;
            out.text = switch (language) {
                case INDONESIAN -> throw new IllegalStateException();
                case ENGLISH -> "How are you?";
                case HINDI -> "आप कैसे हैं?";
                case URDU -> "آپ کیسے ہیں؟";
            };
            changed();
            return true;
        }
        return false;
    }

    private void translateFinal(Line line, Target language) {
        if (phrasebook(line, language)) { pump(); return; }
        Output out = line.output(language);
        out.working = true;
        int attempt = ++out.attempt;
        long before = services.now();
        services.later(15_000, () -> complete(line, language, attempt, before, null));
        services.translate(language, line.source, text -> complete(line, language, attempt, before, text));
    }

    private void complete(Line line, Target language, int attempt, long before, String text) {
        Output out = line.output(language);
        if (out.attempt != attempt || (!history.contains(line) && !other.contains(line))) return;
        ++out.attempt;
        out.working = false;
        String value = clean(text);
        out.failed = value.isEmpty();
        out.text = out.failed ? null : value;
        if (!out.failed && !out.retried) {
            long now = services.now();
            out.translateMs = now - before;
            if (line.end >= 0 && line.liveTarget == language) out.afterEndMs = now - line.end;
        }
        if (language == target) {
            pump();
            if (model() == Model.READY) fillHistory();
            changed();
        }
    }

    void retry(Line line) {
        if (!history.contains(line) || !output(line).failed || model() == Model.LOADING) return;
        Output out = output(line);
        out.failed = false;
        out.retried = true;
        models.remove(target);
        ensureModel();
    }

    int confirmedCount() {
        int count = 0;
        for (Line line : history) if (!line.unconfirmed) count++;
        return count;
    }

    String timingReport() {
        StringBuilder report = new StringBuilder("Dengar · " + target.name());
        int i = 0;
        for (Line line : history) {
            if (line.unconfirmed) continue;
            Output out = output(line);
            report.append("\n\n").append(++i).append(". ").append(line.source)
                    .append('\n').append(out.text == null ? "—" : out.text);
            if (out.phrase) report.append("\nPhrasebook");
            else if (out.retried) report.append("\nRetry");
            else if (out.translateMs >= 0) {
                report.append("\nTranslation ").append(out.translateMs).append(" ms");
                if (out.afterEndMs >= 0)
                    report.append("\nEnd signal to result ").append(out.afterEndMs).append(" ms");
            }
        }
        return report.toString();
    }

    String copy(Copy mode) {
        StringBuilder out = new StringBuilder();
        for (Line line : history) {
            if (line.unconfirmed) continue;
            if (mode != Copy.INDONESIAN && output(line).text == null) continue;
            if (out.length() > 0) out.append(mode == Copy.BOTH ? "\n\n" : "\n");
            if (mode != Copy.TRANSLATION) out.append(line.source);
            if (mode == Copy.BOTH) out.append('\n');
            if (mode != Copy.INDONESIAN) out.append(output(line).text);
        }
        return out.toString();
    }
}
