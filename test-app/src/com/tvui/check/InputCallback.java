package com.tvui.check;

import android.media.tv.TvInputManager;
import android.media.tv.TvView;

/** Reports what the TV says while InputViewActivity shows an input. */
public class InputCallback extends TvView.TvInputCallback {

    private final InputViewActivity host;

    InputCallback(InputViewActivity host) {
        this.host = host;
    }

    @Override
    public void onVideoAvailable(String inputId) {
        host.setStatus(host.label() + ": picture is showing inside TV Check. It works. (Back to close)");
    }

    @Override
    public void onVideoUnavailable(String inputId, int reason) {
        String why;
        switch (reason) {
            case TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING: why = "tuning"; break;
            case TvInputManager.VIDEO_UNAVAILABLE_REASON_WEAK_SIGNAL: why = "no signal"; break;
            case TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING: why = "buffering"; break;
            default: why = "reason " + reason;
        }
        host.setStatus(host.label() + ": connected, no picture yet (" + why + "). (Back to close)");
    }

    @Override
    public void onConnectionFailed(String inputId) {
        host.setStatus(host.label() + ": the TV refused to connect. (Back to close)");
    }

    @Override
    public void onDisconnected(String inputId) {
        host.setStatus(host.label() + ": the TV disconnected it. (Back to close)");
    }
}
