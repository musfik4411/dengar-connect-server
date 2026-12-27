package app.dengar.voice;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;

final class FakeServices implements Session.Services {
    private record Job(long at, int order, Runnable callback) implements Comparable<Job> {
        @Override public int compareTo(Job that) {
            int time = Long.compare(at, that.at);
            return time == 0 ? Integer.compare(order, that.order) : time;
        }
    }
    private final PriorityQueue<Job> clock = new PriorityQueue<>();
    private long now;
    @Override public long now() { return now; }
    final List<Session.Target> languages = new ArrayList<>();
    final List<Session.Target> models = new ArrayList<>();
    private int order;
    Session.Issue issue = Session.Issue.NONE;
    boolean autoPrepare = true;
    boolean closed;
    int finishes, releases, opens;
    Session.Speech speech;
    final List<Consumer<Boolean>> preparations = new ArrayList<>();
    final List<String> sources = new ArrayList<>();
    final List<Consumer<String>> translations = new ArrayList<>();

    @Override public Session.Issue availability() { return issue; }
    @Override public void prepare(Session.Target target, Consumer<Boolean> callback) {
        models.add(target);
        preparations.add(callback);
        if (autoPrepare) callback.accept(true);
    }
    @Override public void listen(Session.Target target, Session.Speech callback) {
        opens++;
        speech = callback;
    }
    String spoken;
    Consumer<Boolean> finished;
    public void read(Session.Target language, String text, Consumer<Boolean> done) {
        spoken = text;
        finished = done;
    }
    public void silence() { spoken = null; }
    @Override public void finishListening() { finishes++; }
    @Override public void releaseRecognizer() { releases++; }
    @Override public void translate(Session.Target target, String source, Consumer<String> callback) {
        languages.add(target);
        sources.add(source);
        translations.add(callback);
    }
    @Override public void later(int ms, Runnable task) {
        clock.add(new Job(now + ms, ++order, task));
    }
    @Override public void close() { closed = true; }
    void advance(int ms) {
        long target = now + ms;
        while (!clock.isEmpty() && clock.peek().at <= target) {
            Job job = clock.remove();
            now = job.at;
            job.callback.run();
        }
        now = target;
    }
}
