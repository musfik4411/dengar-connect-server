package app.dengar.voice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.view.MotionEvent;
import android.widget.Toast;

import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int MIC = 42;
    private Session session;
    private Screen screen;
    private boolean resumed;
    private boolean grantedWhilePaused;
    private AlertDialog dialog;
    private float downX, downY;
    private boolean swiping, eligible;
    private final android.graphics.Rect swipeBounds = new android.graphics.Rect();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        session = ((DengarApp) getApplication()).session(this::createServices);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.main);
        if (Build.VERSION.SDK_INT >= 30) {
            findViewById(R.id.root).setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets padding = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(padding.left, 0, padding.right, padding.bottom);
                android.view.View bar = findViewById(R.id.status_inset);
                if (bar.getLayoutParams().height != padding.top) {
                    bar.getLayoutParams().height = padding.top;
                    bar.requestLayout();
                }
                return insets;
            });
        }
        screen = new Screen(this, session);
        findViewById(R.id.size).setOnClickListener(v -> {
            dialog = new AlertDialog.Builder(this).setTitle(R.string.size_label)
                    .setSingleChoiceItems(R.array.sizes, screen.sizeChoice(), (d, index) -> {
                        screen.setSizeChoice(index);
                        d.dismiss();
                    }).setNegativeButton(android.R.string.cancel, null).show();
        });
        findViewById(R.id.brand).setOnClickListener(v -> {
            if (!session.active() && !((DengarApp)getApplication()).starting)
                startActivity(new Intent(this, CallActivity.class));
        });
        findViewById(R.id.toggle).setOnClickListener(v -> toggle());
        findViewById(R.id.info).setOnClickListener(v -> showNotice(false));
        findViewById(R.id.settings).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                toast(R.string.manual_settings);
            }
        });
        findViewById(R.id.clear).setOnClickListener(v -> {
            dialog = new AlertDialog.Builder(this).setTitle(R.string.confirm_clear)
                    .setMessage(R.string.clear_note)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.clear_confirm, (d, which) -> session.clear()).show();
        });
        findViewById(R.id.copy).setOnClickListener(v -> showCopy());
        screen.render();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        float density = getResources().getDisplayMetrics().density;
        if (screen == null) return super.dispatchTouchEvent(event);
        float dx = event.getX() - downX;
        float dy = Math.abs(event.getY() - downY);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                downX = event.getX();
                downY = event.getY();
                swiping = false;
                eligible = !session.hindiVoice() && findViewById(R.id.scroll).getGlobalVisibleRect(swipeBounds)
                        && swipeBounds.contains((int)event.getRawX(), (int)event.getRawY());
            }
            case MotionEvent.ACTION_POINTER_DOWN -> {
                eligible = false;
                if (swiping) screen.settle();
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!swiping && dy > 10 * density && dy >= Math.abs(dx)) eligible = false;
                if (eligible && !swiping && Math.abs(dx) > 12 * density && Math.abs(dx) > 1.8f * dy) {
                    swiping = true;
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                if (swiping && eligible) screen.drag(dx);
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swiping) {
                    swiping = false;
                    if (eligible && event.getActionMasked() == MotionEvent.ACTION_UP &&
                            Math.abs(dx) >= 48 * density && Math.abs(dx) > dy)
                        screen.step(dx < 0 ? 1 : -1);
                    else screen.settle();
                    return true;
                }
            }
        }
        return swiping || super.dispatchTouchEvent(event);
    }

    Session.Services createServices() { return new PhoneServices(this); }

    private void toggle() {
        if (session.active()) {
            session.stop();
        } else if (!getPreferences(MODE_PRIVATE).getBoolean("backgroundNotice", false)) {
            showNotice(true);
        } else {
            requestMic();
        }
    }

    private void showNotice(boolean start) {
        AlertDialog.Builder notice = new AlertDialog.Builder(this)
                .setTitle(R.string.privacy_title).setMessage(R.string.privacy_message);
        if (start) {
            notice.setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.continue_setup, (d, which) -> {
                        getPreferences(MODE_PRIVATE).edit().putBoolean("backgroundNotice", true).apply();
                        requestMic();
                    });
        } else {
            notice.setPositiveButton(android.R.string.ok, null);
        }
        dialog = notice.show();
    }

    private void requestMic() {
        if (!resumed) return;
        ArrayList<String> permissions = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            permissions.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !getPreferences(MODE_PRIVATE).getBoolean("askedNotification", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedNotification", true).apply();
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (permissions.isEmpty()) beginSession();
        else requestPermissions(permissions.toArray(new String[0]), MIC);
    }

    void beginSession() {
        DengarApp app = (DengarApp) getApplication();
        if (app.starting || session.active() || !resumed) return;
        if (!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled())
            toast(R.string.notifications_off);
        app.starting = true;
        try {
            startForegroundService(new Intent(this, MicService.class).setAction(MicService.START));
        } catch (RuntimeException denied) {
            app.starting = false;
            session.serviceFailed();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != MIC) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            session.denied();
        else if (resumed) beginSession();
        else grantedWhilePaused = true;
    }

    private void showCopy() {
        int count = 0;
        for (Session.Line line : session.lines) if (!line.unconfirmed && session.output(line).text != null) count++;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<String> values = new ArrayList<>();
        for (Session.Copy mode : Session.Copy.values()) {
            String value = session.copy(mode);
            if (value.isEmpty()) continue;
            int name = switch (mode) {
                case BOTH -> R.string.copy_both;
                case TRANSLATION -> Screen.name(session.target());
                case INDONESIAN -> session.hindiVoice() ? R.string.hindi : R.string.indonesian;
            };
            int size = mode == Session.Copy.INDONESIAN ? session.confirmedCount() : count;
            labels.add(getString(R.string.copy_suffix, getString(name), size));
            values.add(value);
        }
        labels.add(getString(R.string.report));
        values.add(session.timingReport());
        dialog = new AlertDialog.Builder(this).setTitle(R.string.copy_title)
                .setItems(labels.toArray(new String[0]), (d, which) -> copyText(values.get(which)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    void copyText(String value) {
        if (value == null || value.isEmpty()) return;
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData data = ClipData.newPlainText(getString(R.string.app_name), value);
        android.os.PersistableBundle extras = new android.os.PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        data.getDescription().setExtras(extras);
        try {
            clipboard.setPrimaryClip(data);
            if (Build.VERSION.SDK_INT < 33) toast(R.string.copied);
        } catch (RuntimeException e) {
            toast(R.string.copy_error);
        }
    }

    private void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    @Override protected void onStart() {
        super.onStart();
        session.observe(screen::render);
        screen.render();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (grantedWhilePaused) {
            grantedWhilePaused = false;
            beginSession();
        } else if (session.issue() == Session.Issue.PERMISSION &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            session.permissionRestored();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onStop() {
        grantedWhilePaused = false;
        session.observe(null);
        super.onStop();
    }


    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}
