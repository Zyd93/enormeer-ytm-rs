package io.github.zyd93.enormeer;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Floating lyrics: the line being sung, in a small bubble over other apps while the app
 * is in the background. Drag it anywhere; a tap opens the app. Needs Android's
 * "Display over other apps" permission (asked for when it's turned on).
 */
final class LyricsOverlay {
    static final Handler UI = new Handler(Looper.getMainLooper());
    static boolean enabled, appVisible = true;
    static String line = "";
    static TextView view;
    static WindowManager.LayoutParams params;

    static boolean allowed(Context c) {
        return Settings.canDrawOverlays(c);
    }

    static void askPermission(Context c) {
        c.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.getPackageName()))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static void setEnabled(Context c, boolean on) {
        enabled = on;
        if (on && !allowed(c)) askPermission(c);
        sync(c);
    }

    static void setLine(Context c, String text) {
        line = text == null ? "" : text;
        UI.post(() -> {
            if (view != null) view.setText(line);
            sync(c);
        });
    }

    static void setAppVisible(Context c, boolean visible) {
        appVisible = visible;
        sync(c);
    }

    /** Shown while it's on, allowed, the app is out of sight and there's a line. */
    static void sync(Context any) {
        // The app's context, never an activity's: the bubble outlives activities.
        final Context c = any.getApplicationContext();
        UI.post(() -> {
            boolean want = enabled && !appVisible && !line.isEmpty() && allowed(c);
            WindowManager wm = (WindowManager) c.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
            if (want && view == null) {
                view = new TextView(c.getApplicationContext());
                float d = c.getResources().getDisplayMetrics().density;
                view.setText(line);
                view.setTextColor(Color.WHITE);
                view.setTextSize(16.5f);
                view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                view.setGravity(Gravity.CENTER);
                view.setShadowLayer(4f, 0f, 1.5f * d, 0x80000000);
                view.setMaxWidth((int) (c.getResources().getDisplayMetrics().widthPixels * 0.84f));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xDC13151C);
                bg.setCornerRadius(22f * d);
                bg.setStroke((int) Math.max(1f, d), 0x33FFFFFF);
                view.setBackground(bg);
                if (Build.VERSION.SDK_INT >= 21) view.setElevation(8f * d);
                int px = (int) (18f * d);
                int py = (int) (10f * d);
                view.setPadding(px, py, px, py);
                params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
                params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                // Where it was dragged last time.
                android.content.SharedPreferences prefs = c.getSharedPreferences("app", Context.MODE_PRIVATE);
                params.x = prefs.getInt("lyrics_x", 0);
                params.y = prefs.getInt("lyrics_y", (int) (120 * c.getResources().getDisplayMetrics().density));
                view.setOnTouchListener(new android.view.View.OnTouchListener() {
                    float downY, startY, downX, startX;
                    long downAt;

                    @Override
                    public boolean onTouch(android.view.View v, MotionEvent e) {
                        switch (e.getAction()) {
                            case MotionEvent.ACTION_DOWN:
                                downY = e.getRawY(); downX = e.getRawX(); startY = params.y; startX = params.x; downAt = e.getEventTime();
                                return true;
                            case MotionEvent.ACTION_MOVE:
                                params.y = (int) (startY + e.getRawY() - downY);
                                params.x = (int) (startX + e.getRawX() - downX);
                                try {
                                    wm.updateViewLayout(view, params);
                                } catch (RuntimeException ignored) {
                                }
                                return true;
                            case MotionEvent.ACTION_UP:
                                c.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
                                    .putInt("lyrics_x", params.x).putInt("lyrics_y", params.y).apply();
                                if (e.getEventTime() - downAt < 250 && Math.abs(e.getRawY() - downY) < 20) {
                                    c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                                }
                                return true;
                            default:
                                return false;
                        }
                    }
                });
                try {
                    wm.addView(view, params);
                } catch (RuntimeException e) {
                    // The permission taken back, or no window to show over.
                    android.util.Log.w("enormeer", "floating lyrics: " + e);
                    view = null;
                }
            } else if (!want && view != null) {
                try {
                    wm.removeView(view);
                } catch (RuntimeException ignored) {
                }
                view = null;
            }
        });
    }
}
