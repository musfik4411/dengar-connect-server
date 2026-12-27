package app.dengar.voice;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static app.dengar.voice.Session.Issue;
import static app.dengar.voice.Session.Phase;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/** Reuse finished rows. Bind a revision into the last slot, without scrolling readers away. */
final class Screen {
    private final MainActivity host;
    private final Session model;
    private final LinearLayout results;
    private final ScrollView scroll;
    private final TextView title, hint, status;
    private final Button toggle;
    private final boolean shortScreen;
    private int actionLabel;
    private boolean following = true;
    private int lastRows;
    private int sizeChoice;
    private Session.Target shownTarget;
    private final float density;
    private static final int[] SIZES = {18, 21, 25};

    Screen(MainActivity host, Session model) {
        this.host = host;
        this.model = model;
        density = host.getResources().getDisplayMetrics().density;
        sizeChoice = host.getPreferences(0).getInt("readingSize", 0);
        results = host.findViewById(R.id.results);
        scroll = host.findViewById(R.id.scroll);
        title = host.findViewById(R.id.title);
        hint = host.findViewById(R.id.hint);
        status = host.findViewById(R.id.status);
        toggle = host.findViewById(R.id.toggle);
        Button boost = host.findViewById(R.id.boost);
        host.findViewById(R.id.input_id).setOnClickListener(v -> { if (model.hindiVoice()) model.switchVoice(); });
        host.findViewById(R.id.input_hi).setOnClickListener(v -> { if (!model.hindiVoice()) model.switchVoice(); });
        host.findViewById(R.id.read_aloud).setOnClickListener(v -> {
            model.toggleRead();
            if (model.aloud()) android.widget.Toast.makeText(host, R.string.read_notice, android.widget.Toast.LENGTH_LONG).show();
        });
        boost.setOnClickListener(v -> model.toggleBoost());
        boost.setTooltipText(host.getString(R.string.mic_mode));
        host.findViewById(R.id.latest).setOnClickListener(v -> {
            following = true;
            visible(R.id.latest, false);
            scroll.smoothScrollTo(0, Math.max(0, results.getHeight() - scroll.getHeight()));
        });
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (y < oldY && scroll.canScrollVertically(1)) following = false;
            if (!scroll.canScrollVertically(1)) following = true;
            visible(R.id.latest, !following && lastRows > 0);
        });
        shortScreen = host.getResources().getConfiguration().screenHeightDp < 500;
        if (shortScreen) {
            visible(R.id.voice_art, false);
            visible(R.id.empty_target, false);
            visible(R.id.placeholder, false);
        }
        if (shortScreen && host.getResources().getConfiguration().screenWidthDp >= 520) {
            LinearLayout languages = host.findViewById(R.id.language_rows);
            languages.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < languages.getChildCount(); i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins((int)((i == 0 ? 12 : 4) * density), 0,
                        (int)((i == 0 ? 4 : 12) * density), 0);
                languages.getChildAt(i).setLayoutParams(lp);
            }
            LinearLayout actions = host.findViewById(R.id.actions);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            host.findViewById(R.id.assist).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            toggle.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            host.findViewById(R.id.read_aloud).setPaddingRelative(0, 0, (int)(12 * density), 0);
        }
        host.findViewById(R.id.tab_en).setOnClickListener(v -> model.select(Session.Target.ENGLISH));
        host.findViewById(R.id.tab_hi).setOnClickListener(v -> model.select(Session.Target.HINDI));
        host.findViewById(R.id.tab_ur).setOnClickListener(v -> model.select(Session.Target.URDU));
        host.findViewById(R.id.retry_model).setOnClickListener(v -> model.retryModel());
    }

    int sizeChoice() { return sizeChoice; }

    void setSizeChoice(int index) {
        sizeChoice = index;
        host.getPreferences(0).edit().putInt("readingSize", index).apply();
        for (int i = 1; i < results.getChildCount(); i++) sizeRow(results.getChildAt(i));
        if (following) scroll.post(() -> {
            if (following) scroll.scrollTo(0, Math.max(0, results.getHeight() - scroll.getHeight()));
        });
    }

    private void sizeRow(View row) {
        int size = SIZES[sizeChoice];
        TextView translation = row.findViewById(R.id.translation);
        translation.setTextSize(size + (model.target() == Session.Target.URDU ? 3 : 0));
        for (int id : new int[]{R.id.translated_hinglish, R.id.source, R.id.hinglish})
            ((TextView)row.findViewById(id)).setTextSize(size - 3);
    }

    private Session.Target adjacent(int step) {
        int next = model.target().ordinal() + step;
        if (model.hindiVoice() || next < 0 || next > Session.Target.URDU.ordinal()) return null;
        return Session.Target.values()[next];
    }

    void drag(float dx) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        results.animate().cancel();
        float limit = (adjacent(dx < 0 ? 1 : -1) == null ? 12 : 56) * density;
        results.setAlpha(1);
        results.setTranslationX(limit * (float)Math.tanh(dx * .55f / limit));
    }

    void step(int direction) {
        Session.Target target = adjacent(direction);
        if (target == null) settle();
        else model.select(target);
    }

    void settle() {
        results.animate().cancel();
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            results.setTranslationX(0);
            results.setAlpha(1);
            return;
        }
        results.animate().translationX(0).alpha(1).setDuration(190)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
    }

    static int name(Session.Target language) {
        return switch (language) {
            case INDONESIAN -> R.string.indonesian;
            case ENGLISH -> R.string.english;
            case HINDI -> R.string.hindi;
            case URDU -> R.string.urdu;
        };
    }

    private void direction(TextView view, boolean translated) {
        boolean rtl = translated && model.target() == Session.Target.URDU;
        view.setTextLocale(translated ? Locale.forLanguageTag(model.target().tag) : Locale.ENGLISH);
        view.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        view.setTextAlignment(rtl ? View.TEXT_ALIGNMENT_VIEW_END : View.TEXT_ALIGNMENT_VIEW_START);
    }

    private void renderLanguage() {
        Session.Target target = model.target();
        if (shownTarget != null && shownTarget != target && results.isLaidOut()
                && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            results.animate().cancel();
            results.setTranslationX((target.ordinal() > shownTarget.ordinal() ? 26 : -26) * density);
            results.setAlpha(.78f);
            settle();
        }
        shownTarget = target;
        boolean hindi = model.hindiVoice();
        View input = host.findViewById(R.id.input_hi);
        if (input.isSelected() != hindi) {
            results.removeViews(1, results.getChildCount() - 1);
            following = true;
            lastRows = 0;
        }
        input.setSelected(hindi);
        host.findViewById(R.id.input_id).setSelected(!hindi);
        visible(R.id.tab_en, !hindi);
        visible(R.id.tab_hi, !hindi);
        visible(R.id.tab_ur, !hindi);
        visible(R.id.output_id, hindi);
        host.findViewById(R.id.tab_en).setSelected(target == Session.Target.ENGLISH);
        host.findViewById(R.id.tab_hi).setSelected(target == Session.Target.HINDI);
        host.findViewById(R.id.tab_ur).setSelected(target == Session.Target.URDU);
        TextView targetName = host.findViewById(R.id.empty_target);
        targetName.setText(name(target));
        TextView placeholder = host.findViewById(R.id.placeholder);
        direction(placeholder, true);
        placeholder.setText(switch (target) {
            case INDONESIAN -> R.string.id_hint;
            case ENGLISH -> R.string.translated_hint;
            case HINDI -> R.string.hindi_hint;
            case URDU -> R.string.urdu_hint;
        });
        boolean failed = model.model() == Session.Model.FAILED;
        boolean showModel = failed || model.model() == Session.Model.LOADING;
        TextView message = host.findViewById(R.id.model_status);
        visible(R.id.model_status, showModel && model.phase() != Phase.SETUP);
        visible(R.id.retry_model, failed);
        if (showModel) message.setText(host.getString(failed ? R.string.model_failed :
                R.string.preparing, host.getString(name(target))));
    }

    private void visible(int id, boolean show) {
        host.findViewById(id).setVisibility(show ? VISIBLE : GONE);
    }

    void render() {
        android.widget.Switch read = host.findViewById(R.id.read_aloud);
        read.setChecked(model.aloud());
        read.setText(model.voiceError() ? R.string.voice_error : model.speaking() ? R.string.reading : R.string.read_aloud);
        Phase phase = model.phase();
        boolean active = model.active();
        host.findViewById(R.id.root).setKeepScreenOn(active && phase != Phase.SETUP);
        boolean empty = model.lines.isEmpty() && model.draft() == null;
        boolean problem = !active && model.issue() != Issue.NONE;
        boolean preparing = phase == Phase.SETUP;
        boolean stopping = phase == Phase.STOPPING;
        Button boost = host.findViewById(R.id.boost);
        visible(R.id.boost, android.os.Build.VERSION.SDK_INT >= 33);
        boost.setText(model.fallback() && active ? R.string.fallback : model.boost() ? R.string.soft : R.string.normal);
        boost.setEnabled(!active);
        visible(R.id.brand, !active || !model.fallback());
        TextView brand = host.findViewById(R.id.brand);
        brand.setText(active ? R.string.app_name : R.string.connect);
        brand.setEnabled(!active);
        renderLanguage();
        visible(R.id.empty, empty);
        results.setGravity(empty ? android.view.Gravity.CENTER_VERTICAL : android.view.Gravity.TOP);
        visible(R.id.toolbar, !shortScreen || !active);
        visible(R.id.attribution, !empty);
        visible(R.id.copy, !active && model.confirmedCount() > 0);
        visible(R.id.clear, !active && !model.lines.isEmpty());
        visible(R.id.info, !active);
        visible(R.id.settings, model.issue() == Issue.PERMISSION);
        visible(R.id.credit, empty && !active && !shortScreen);
        visible(R.id.status, !empty || shortScreen);


        int label = switch (phase) {
            case IDLE -> problem ? problemText(model.issue()) :
                    empty ? R.string.empty_heading : R.string.idle;
            case SETUP -> R.string.setup;
            case STARTING -> model.issue() == Issue.SILENCE || model.issue() == Issue.UNCLEAR
                    ? R.string.silence_retry : R.string.starting;
            case LISTENING -> R.string.listening;
            case PROCESSING -> R.string.processing;
            case STOPPING -> R.string.stopping;
            case GAP -> switch (model.issue()) {
                case SILENCE -> R.string.silence_retry;
                case UNCLEAR -> R.string.unclear_retry;
                case BUSY -> R.string.busy_retry;
                default -> R.string.again;
            };
        };
        if (empty) title.setText(problem ? R.string.idle : label);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hint.setText(problem ? label : !active ? R.string.empty_hint :
                preparing ? R.string.setup_hint : R.string.listen_hint);
        hint.setTextColor(host.getColor(problem ? R.color.warning : R.color.muted));
        status.setTextColor(host.getColor(problem ? R.color.warning : active ? R.color.teal : R.color.muted));
        if (!host.getString(label).contentEquals(status.getText())) status.setText(label);
        int action = !active ? R.string.start : preparing ? android.R.string.cancel :
                stopping ? R.string.stopping : R.string.stop;
        if (actionLabel != action) setButton(action, active, stopping);

        int rows = model.lines.size() + (model.draft() == null ? 0 : 1);
        while (results.getChildCount() > rows + 1) results.removeViewAt(results.getChildCount() - 1);
        for (int i = 0; i < rows; i++) {
            boolean provisional = i == model.lines.size();
            Session.Line line = provisional ? model.draft() : model.lines.get(i);
            View row = results.getChildAt(i + 1);
            if (row == null) {
                row = host.getLayoutInflater().inflate(R.layout.line, results, false);
                results.addView(row);
            }
            if (row.getTag() == line && row.isActivated() == line.unconfirmed && model.output(line).text != null &&
                    row.findViewById(R.id.translation).getTag() == model.output(line)) continue;
            bind(row, i, line, provisional);
        }
        if (empty) following = true;
        visible(R.id.latest, !following && rows > 0);
        if (following && rows > lastRows) {
            results.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                        int ol, int ot, int or, int ob) {
                    v.removeOnLayoutChangeListener(this);
                    if (following && scroll.canScrollVertically(1))
                        scroll.smoothScrollTo(0, Math.max(0, results.getHeight() - scroll.getHeight()));
                }
            });
        }
        lastRows = rows;
    }

    private void setButton(int action, boolean active, boolean stopping) {
        actionLabel = action;
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(1000);
        pill.setColor(host.getColor(stopping ? R.color.muted : active ? R.color.red : R.color.teal));
        toggle.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), pill, null));
        toggle.setEnabled(!stopping);
        String text = host.getString(action);
        SpannableString label = new SpannableString("   " + text);
        label.setSpan(new ImageSpan(host, active ? R.drawable.stop : R.drawable.mic), 0, 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        toggle.setText(label);
        toggle.setContentDescription(active ? text : text + ". " + host.getString(R.string.translate));
    }

    private void bind(View row, int index, Session.Line line, boolean provisional) {
        row.setTag(line);
        row.setActivated(line.unconfirmed);
        TextView label = row.findViewById(R.id.label);
        TextView source = row.findViewById(R.id.source);
        TextView translation = row.findViewById(R.id.translation);
        Button retry = row.findViewById(R.id.retry);
        Session.Output output = model.output(line);
        boolean holding = output.text == null && output.held != null && !output.failed &&
                model.model() == Session.Model.READY;
        int state = line.unconfirmed ? R.string.unconfirmed : provisional || holding ? R.string.draft : line.check ? R.string.check : R.string.done;
        label.setText(String.format(Locale.US, "%02d   %s", index + 1, host.getString(state)));
        label.setTextColor(provisional || line.unconfirmed || holding || line.check ? 0xff945100 : 0xff09634f);
        source.setTextLocale(Locale.forLanguageTag(model.target().voice()));
        if (!line.source.contentEquals(source.getText())) source.setText(LocalWords.mark(line.source));
        TextView roman = row.findViewById(R.id.hinglish);
        Runnable updateRoman = () -> {
            boolean show = model.hindiVoice() && source.getVisibility() == VISIBLE;
            if (show) {
                String value = Hinglish.render(line.source);
                show = !value.equals(line.source);
                if (show) roman.setText(LocalWords.mark(host.getString(R.string.hinglish, value)));
            }
            roman.setVisibility(show ? VISIBLE : GONE);
        };
        updateRoman.run();
        Button fold = row.findViewById(R.id.fold);
        fold.setOnClickListener(v -> {
            boolean open = source.getVisibility() != VISIBLE;
            source.setVisibility(open ? VISIBLE : GONE);
            row.findViewById(R.id.target).setVisibility(open ? VISIBLE : GONE);
            updateRoman.run();
            fold.setText(open ? R.string.hide_source : R.string.show_source);
        });
        View card = row.findViewById(R.id.card);
        TextView times = row.findViewById(R.id.timings);
        times.setVisibility(GONE);
        if (!provisional && output.translateMs >= 0) {
            String details = host.getString(R.string.duration, output.translateMs);
            if (output.afterEndMs >= 0) {
                details += "\n" + host.getString(R.string.end_duration, output.afterEndMs);
            }
            times.setText(details);
            card.setOnClickListener(v -> times.setVisibility(times.getVisibility() == VISIBLE ? GONE : VISIBLE));
        } else {
            card.setOnClickListener(null);
            card.setClickable(false);
        }
        TextView target = row.findViewById(R.id.target);
        target.setVisibility(source.getVisibility() == VISIBLE ? VISIBLE : GONE);
        String language = host.getString(model.hindiVoice() ? R.string.hindi : R.string.indonesian);
        target.setText(output.phrase ? language + "  ·  " + host.getString(R.string.phrasebook) : language);
        translation.setTag(output.text == null ? null : output);
        direction(translation, output.text != null || holding);
        ImageButton copy = row.findViewById(R.id.copy_line);
        copy.setVisibility(!provisional && !line.unconfirmed && output.text != null ? VISIBLE : GONE);
        copy.setOnClickListener(v -> host.copyText(output.text));
        sizeRow(row);
        if (output.text != null || holding) {
            String shown = holding ? output.held : output.text;
            if (!shown.contentEquals(translation.getText())) translation.setText(LocalWords.mark(shown));
        } else {
            boolean waiting = model.model() == Session.Model.LOADING;
            boolean unavailable = model.model() == Session.Model.FAILED;
            translation.setText(waiting ? R.string.setup : unavailable ? R.string.failed :
                    !output.failed ? R.string.pending : provisional ? R.string.preview_failed : R.string.failed);
        }
        TextView translatedRoman = row.findViewById(R.id.translated_hinglish);
        String hindi = holding ? output.held : output.text;
        if (model.target() == Session.Target.HINDI && hindi != null) {
            if (!hindi.equals(translatedRoman.getTag())) {
                translatedRoman.setTag(hindi);
                String spelling = Hinglish.render(hindi);
                translatedRoman.setText(spelling.equals(hindi) ? "" :
                        LocalWords.mark(host.getString(R.string.hinglish, spelling)));
            }
            translatedRoman.setVisibility(translatedRoman.length() > 0 ? VISIBLE : GONE);
        } else {
            translatedRoman.setVisibility(GONE);
        }
        retry.setVisibility(!provisional && output.failed && model.model() == Session.Model.READY ? VISIBLE : GONE);
        retry.setOnClickListener(v -> model.retry(line));
    }

    private static int problemText(Issue issue) {
        return switch (issue) {
            case PERMISSION -> R.string.problem_permission;
            case AUDIO -> R.string.problem_audio;
            case NETWORK -> R.string.problem_network;
            case SERVICE -> R.string.problem_service;
            case LANGUAGE -> R.string.problem_language;
            case BUSY -> R.string.problem_busy;
            case LIMIT -> R.string.problem_limit;
            case MODEL -> R.string.problem_model;
            case SILENCE -> R.string.problem_silence;
            case UNCLEAR -> R.string.problem_unclear;
            case TIMEOUT -> R.string.problem_timeout;
            case INTERRUPTED -> R.string.problem_interrupted;
            case NONE -> R.string.idle;
        };
    }
}
