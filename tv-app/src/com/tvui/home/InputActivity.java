package com.tvui.home;

import android.app.Activity;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Shows an HDMI, AV or Live TV input full screen inside the launcher, so Back
 * returns straight to TV Home. A label shows while the picture starts.
 */
public class InputActivity extends Activity {

    static final String EXTRA_INPUT = "input_id";
    static final String EXTRA_LABEL = "input_label";

    private TvView tv;
    private TextView status;
    private String label;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String inputId = getIntent().getStringExtra(EXTRA_INPUT);
        label = getIntent().getStringExtra(EXTRA_LABEL);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        tv = new TvView(this);
        root.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(20);
        status.setBackgroundColor(0xCC0B0B0E);
        int p = Math.round(16 * getResources().getDisplayMetrics().density);
        status.setPadding(p * 2, p, p * 2, p);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.topMargin = p * 2;
        lp.leftMargin = p * 2;
        root.addView(status, lp);
        setContentView(root);

        say(label + "  ·  Back returns Home", false);
        tv.setCallback(new TvView.TvInputCallback() {
            @Override public void onVideoAvailable(String id) { say(label, true); }
            @Override public void onVideoUnavailable(String id, int reason) {
                say(label + ": " + (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_WEAK_SIGNAL ? "no signal" : "starting…"), false);
            }
            @Override public void onConnectionFailed(String id) { say(label + ": the TV refused to show this input", false); }
            @Override public void onDisconnected(String id) { say(label + ": disconnected", false); }
        });
        try {
            boolean tuner = getIntent().getBooleanExtra("tuner", false);
            tv.tune(inputId, tuner ? null : TvContract.buildChannelUriForPassthroughInput(inputId));
        } catch (RuntimeException e) {
            say(label + ": the TV refused (" + e.getClass().getSimpleName() + ")", false);
        }
    }

    /** Shows a label; when hide is true it fades out after a few seconds. */
    private void say(String s, boolean hide) {
        ui.post(() -> {
            status.setText(s);
            status.animate().cancel();
            status.setAlpha(1f);
            if (hide) status.animate().alpha(0f).setStartDelay(3000).setDuration(400).start();
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        tv.reset();
        finish();
    }
}
