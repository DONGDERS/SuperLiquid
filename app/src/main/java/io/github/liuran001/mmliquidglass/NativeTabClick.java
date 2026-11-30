package io.github.liuran001.mmliquidglass;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

final class NativeTabClick {
    private static final String TAOBAO_INDICATOR =
            "com.taobao.tao.navigation.NavigationTabIndicatorView";

    private NativeTabClick() {}

    static void forward(View tab) {
        if (LiquidGlassModule.app() != HostApp.TAOBAO || !isTaobaoIndicator(tab)
                || tab.getWidth() <= 0 || tab.getHeight() <= 0) {
            tab.performClick();
            return;
        }
        // Taobao handles native single/repeat taps in the indicator's GestureDetector.
        // performClick only invokes the TabWidget listener and skips that path.
        long now = SystemClock.uptimeMillis();
        float x = tab.getWidth() * 0.5f;
        float y = tab.getHeight() * 0.5f;
        send(tab, now, MotionEvent.ACTION_DOWN, x, y);
        send(tab, now, MotionEvent.ACTION_UP, x, y);
    }

    private static void send(View tab, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(time, time, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            tab.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static boolean isTaobaoIndicator(View tab) {
        for (Class<?> type = tab.getClass(); type != null; type = type.getSuperclass()) {
            if (TAOBAO_INDICATOR.equals(type.getName())) return true;
        }
        return false;
    }
}
