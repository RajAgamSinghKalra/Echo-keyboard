package com.echokey;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Powers the Reply feature (and scrolling) — no screen recording involved:
 *   1. takes real screenshots via AccessibilityService.takeScreenshot();
 *   2. scrolls the chat backward to gather older messages for context;
 *   3. runs bundled OCR and RunAnywhere reply generation on this device.
 */
public class EchoAccessibilityService extends AccessibilityService {

    private static final String TAG = "EchoKey";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    interface Callback {
        void onResult(String reply, String transcript);
        void onError(String message);
        default void onProgress(String stage) {}
    }

    static volatile EchoAccessibilityService instance;
    private AccessibilityNodeInfo lastEditable; // the target app's focused input

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg != null && pkg.toString().equals(getPackageName())) return; // ignore our own overlay
        AccessibilityNodeInfo src = event.getSource();
        if (src == null) return;
        try {
            if (src.isEditable() && src.isFocused()) {
                if (lastEditable != null && lastEditable != src) lastEditable.recycle();
                lastEditable = src;
                return; // keep the reference
            }
        } catch (Exception ignore) {}
        src.recycle();
    }

    @Override
    public void onInterrupt() {}

    static boolean available() {
        return instance != null;
    }

    /** Screenshot the chat (+ scroll for older context), then OCR + draft locally.
     *  cropBottomPx trims our own keyboard off the bottom so OCR doesn't read the keys. */
    void captureReply(Context ctx, String persona, int cropBottomPx, Callback cb) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            cb.onError("Reply requires Android 11 or newer; Voice still works on this device");
            return;
        }
        IO.execute(() -> {
            try {
                List<Bitmap> shots = new ArrayList<>();
                Bitmap first = cropKeyboard(screenshot(), cropBottomPx);
                Log.d(TAG, "reply: first shot " + (first != null ? first.getWidth() + "x" + first.getHeight() : "NULL"));
                if (first != null) shots.add(first);
                int scrolls = Prefs.maxScrolls(ctx), scrolled = 0;
                for (int i = 0; i < scrolls; i++) {
                    if (!scrollBack()) break;
                    scrolled++;
                    sleep(1100); // takeScreenshot is rate-limited to ~1/sec
                    Bitmap b = cropKeyboard(screenshot(), cropBottomPx);
                    if (b != null) shots.add(b);
                }
                for (int i = 0; i < scrolled; i++) scrollForwardSafe();
                Log.d(TAG, "reply: " + shots.size() + " screenshot(s)");
                if (shots.isEmpty()) { cb.onError("couldn't take a screenshot"); return; }

                cb.onProgress("Reading chat locally…");
                StringBuilder transcript = new StringBuilder();
                for (int i = shots.size() - 1; i >= 0; i--) {
                    Bitmap shot = shots.get(i);
                    String page = LocalOcr.readChat(shot);
                    if (!page.isEmpty()) {
                        if (transcript.length() > 0) transcript.append('\n');
                        transcript.append(page);
                    }
                    shot.recycle();
                }
                if (transcript.length() == 0) {
                    cb.onError("No readable chat text was found");
                    return;
                }
                cb.onProgress("Writing reply on device…");
                String localTranscript = transcript.toString();
                EchoAI.draftReply(localTranscript, persona, new EchoAI.TextCb() {
                    @Override public void result(String reply) {
                        cb.onResult(reply, localTranscript);
                    }
                    @Override public void failed(String err) {
                        cb.onError(err);
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "reply: capture failed", e);
                cb.onError(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        });
    }

    /** Blocking screen grab via the accessibility screenshot API (no MediaProjection). */
    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    private Bitmap screenshot() {
        final Bitmap[] out = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    try (HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) { out[0] = hw.copy(Bitmap.Config.ARGB_8888, false); hw.recycle(); }
                    } catch (Exception e) {
                        Log.e(TAG, "screenshot convert", e);
                    } finally { latch.countDown(); }
                }
                @Override public void onFailure(int errorCode) {
                    Log.e(TAG, "screenshot failed code=" + errorCode);
                    latch.countDown();
                }
            });
            latch.await(6, TimeUnit.SECONDS);
        } catch (Exception e) {
            Log.e(TAG, "takeScreenshot", e);
        }
        return out[0];
    }

    /** Trim `cropBottomPx` off the bottom (our keyboard) so it isn't OCR'd. */
    private Bitmap cropKeyboard(Bitmap shot, int cropBottomPx) {
        if (shot == null) return null;
        if (cropBottomPx <= 0 || shot.getHeight() - cropBottomPx < 200) return shot;
        try {
            Bitmap cropped = Bitmap.createBitmap(shot, 0, 0, shot.getWidth(), shot.getHeight() - cropBottomPx);
            if (cropped != shot) shot.recycle();
            return cropped;
        } catch (Exception e) {
            return shot;
        }
    }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignore) {} }

    /** Put text into the remembered field. replace=true overwrites, false appends. */
    boolean injectText(String text, boolean replace) {
        AccessibilityNodeInfo node = lastEditable;
        if (node == null) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            }
        }
        if (node == null) return false;
        try {
            node.refresh();
            CharSequence existing = node.getText();
            String base = existing == null ? "" : existing.toString();
            String out = replace ? text
                    : (base.isEmpty() ? text : base + (base.endsWith(" ") ? "" : " ") + text);
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, out);
            return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (Exception e) {
            return false;
        }
    }

    /** Scroll the chat up to reveal older messages. Returns true if something scrolled. */
    boolean scrollBack() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo s = findScrollable(root);
        boolean ok = false;
        if (s != null) {
            ok = s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            s.recycle();
        }
        root.recycle();
        return ok;
    }

    /** Scroll forward (back toward newest) to restore the chat's position. */
    void scrollForwardSafe() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        AccessibilityNodeInfo s = findScrollable(root);
        if (s != null) { s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); s.recycle(); }
        root.recycle();
    }

    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isScrollable()) return AccessibilityNodeInfo.obtain(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            AccessibilityNodeInfo found = findScrollable(child);
            if (child != found) child.recycle();
            if (found != null) return found;
        }
        return null;
    }
}
