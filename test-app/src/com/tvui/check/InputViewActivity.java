package com.tvui.check;

import android.app.Activity;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.media.tv.TvView;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Shows an HDMI or AV input inside TV Check, the way a launcher would show the
 * set-top box without asking the TV's own app to switch. Back closes it.
 */
public class InputViewActivity extends Activity {

    static final String EXTRA_INPUT = "input_id";
    static final String EXTRA_LABEL = "input_label";

    private TvView tv;
    private TextView status;
    private String label;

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
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = p * 2;
        root.addView(status, lp);
        setContentView(root);

        setStatus("Connecting to " + label + "…  (Back to close)");
        tv.setCallback(new InputCallback(this));
        try {
            tv.tune(inputId, TvContract.buildChannelUriForPassthroughInput(inputId));
        } catch (RuntimeException e) {
            setStatus(label + ": the TV refused (" + e.getClass().getSimpleName() + "). Back to close.");
        }
    }

    void setStatus(String s) {
        status.setText(s);
        MainActivity.sourceResult = s;
    }

    String label() {
        return label;
    }

    @Override
    protected void onStop() {
        super.onStop();
        tv.reset();
        finish();
    }
}
