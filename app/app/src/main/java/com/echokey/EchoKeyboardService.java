package com.echokey;

import android.Manifest;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.inputmethodservice.Keyboard;
import android.inputmethodservice.KeyboardView;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;

/**
 * EchoKey keyboard. A normal QWERTY plus two actions in the top bar:
 *   🎤  hold-free tap to dictate — RunAnywhere transcribes locally and inserts the text.
 *   ✦   read the chat you're in and suggest a reply — tap the suggestion to insert.
 * Text goes in through the input connection, so it works in every app.
 */
public class EchoKeyboardService extends InputMethodService
        implements KeyboardView.OnKeyboardActionListener {

    private static final String TAG = "EchoKey";

    private View inputRoot;
    private KeyboardView kv;
    private Keyboard qwerty, symbols;
    private boolean caps = true;
    private boolean symbolsMode = false;

    private TextView voiceBtn, suggestion;
    private volatile boolean recording;
    private AudioRecord recorder;
    private Thread recordingThread;
    private String lastReply = "";

    @Override
    public View onCreateInputView() {
        View root = getLayoutInflater().inflate(R.layout.keyboard, null);
        inputRoot = root;
        voiceBtn = root.findViewById(R.id.voiceBtn);
        TextView replyBtn = root.findViewById(R.id.replyBtn);
        suggestion = root.findViewById(R.id.suggestion);
        kv = root.findViewById(R.id.keyboard);

        qwerty = new Keyboard(this, R.xml.qwerty);
        symbols = new Keyboard(this, R.xml.symbols);
        kv.setKeyboard(qwerty);
        kv.setOnKeyboardActionListener(this);
        kv.setPreviewEnabled(false);

        voiceBtn.setOnClickListener(v -> toggleVoice());
        replyBtn.setOnClickListener(v -> doReply());
        suggestion.setOnClickListener(v -> {
            if (!lastReply.isEmpty()) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.commitText(lastReply, 1);
                suggestion.setText("");
                lastReply = "";
            }
        });
        return root;
    }

    @Override
    public void onStartInputView(android.view.inputmethod.EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        Prefs.load(this);
        if (suggestion != null && lastReply.isEmpty()) suggestion.setText("");
    }

    // --- QWERTY typing ---------------------------------------------------------------
    @Override
    public void onKey(int primaryCode, int[] keyCodes) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        switch (primaryCode) {
            case Keyboard.KEYCODE_DELETE:
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.length() > 0) ic.commitText("", 1);
                else ic.deleteSurroundingText(1, 0);
                break;
            case Keyboard.KEYCODE_SHIFT:
                caps = !caps;
                kv.setShifted(caps);
                kv.invalidateAllKeys();
                break;
            case Keyboard.KEYCODE_MODE_CHANGE:
                symbolsMode = !symbolsMode;
                kv.setKeyboard(symbolsMode ? symbols : qwerty);
                break;
            case Keyboard.KEYCODE_DONE:
                ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
                ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
                break;
            case 32:
                ic.commitText(" ", 1);
                break;
            default:
                char c = (char) primaryCode;
                if (Character.isLetter(c) && caps) c = Character.toUpperCase(c);
                ic.commitText(String.valueOf(c), 1);
                if (caps && !symbolsMode) { caps = false; kv.setShifted(false); kv.invalidateAllKeys(); }
        }
    }

    // --- Voice -----------------------------------------------------------------------
    private void toggleVoice() {
        if (recording) { Log.d(TAG, "voice: stop tapped"); recording = false; return; }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "voice: RECORD_AUDIO not granted");
            suggestion.setText("Grant mic in the EchoKey app (step 3)");
            toast("Grant microphone in the EchoKey app first");
            return;
        }
        int min = AudioRecord.getMinBufferSize(16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(min, 16000 * 2); // >=1s
        Log.d(TAG, "voice: minBuf=" + min + " bufSize=" + bufSize);
        try {
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
        } catch (Exception e) {
            Log.e(TAG, "voice: AudioRecord ctor failed", e);
            suggestion.setText("Mic error: " + e.getMessage());
            return;
        }
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "voice: AudioRecord not initialized, state=" + recorder.getState());
            suggestion.setText("Mic unavailable (state " + recorder.getState() + ")");
            try { recorder.release(); } catch (Exception ignore) {}
            return;
        }
        recording = true;
        voiceBtn.setText("● stop");
        suggestion.setText("Listening… tap ● stop when done");
        try {
            recorder.startRecording();
        } catch (Exception e) {
            Log.e(TAG, "voice: start failed", e);
            recording = false;
            try { recorder.release(); } catch (Exception ignore) {}
            recorder = null;
            voiceBtn.setText("🎤");
            suggestion.setText("Mic could not start");
            return;
        }
        Log.d(TAG, "voice: recording started, recordingState=" + recorder.getRecordingState());
        final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        final AudioRecord activeRecorder = recorder;
        recordingThread = new Thread(() -> {
            byte[] buf = new byte[4096];
            int totalRead = 0, negReads = 0;
            while (recording) {
                int n = activeRecorder.read(buf, 0, buf.length);
                if (n > 0) { pcm.write(buf, 0, n); totalRead += n; }
                else if (n < 0) { negReads++; Log.e(TAG, "voice: read error " + n); if (negReads > 5) break; }
            }
            try { activeRecorder.stop(); } catch (Exception ignore) {}
            try { activeRecorder.release(); } catch (Exception ignore) {}
            if (recorder == activeRecorder) recorder = null;
            byte[] audio = pcm.toByteArray();
            Log.d(TAG, "voice: captured " + audio.length + " bytes (" + (audio.length / 32000.0) + "s)");
            runOnUi(() -> { voiceBtn.setText("🎤"); suggestion.setText("Transcribing…"); });
            if (audio.length < 3200) { // <0.1s
                Log.w(TAG, "voice: too little audio");
                runOnUi(() -> { suggestion.setText(""); toast("Nothing recorded — hold longer"); });
                return;
            }
            long t = SystemClock.elapsedRealtime();
            EchoAI.transcribe(audio, new EchoAI.TextCb() {
                @Override public void result(String text) {
                    Log.d(TAG, "voice: local STT in " +
                            (SystemClock.elapsedRealtime() - t) + "ms, " + text.length() + " chars");
                    runOnUi(() -> {
                        suggestion.setText("");
                        InputConnection ic = getCurrentInputConnection();
                        if (ic == null) { Log.e(TAG, "voice: no InputConnection"); toast("No text field focused"); return; }
                        if (!text.isEmpty()) ic.commitText(text + " ", 1);
                        else toast("Didn't catch that");
                    });
                }

                @Override public void failed(String err) {
                    Log.e(TAG, "voice: local STT failed: " + err);
                    runOnUi(() -> {
                        suggestion.setText("Voice error: " + err);
                        toast("Voice failed: " + err);
                    });
                }
            });
        }, "EchoKey-voice");
        recordingThread.start();
    }

    // --- Reply -----------------------------------------------------------------------
    private void doReply() {
        EchoAccessibilityService svc = EchoAccessibilityService.instance;
        Log.d(TAG, "reply: tapped, accessibility=" + (svc != null));
        if (svc == null) {
            suggestion.setText("Enable EchoKey accessibility (step 4)");
            toast("Enable EchoKey accessibility first");
            return;
        }
        suggestion.setText("Reading chat…");
        final long t0 = SystemClock.elapsedRealtime();
        int kbPx = inputRoot != null ? inputRoot.getHeight() : 0; // crop our own keyboard out of the shot
        Log.d(TAG, "reply: keyboard height=" + kbPx + "px");
        svc.captureReply(this, Prefs.persona(this), kbPx, new EchoAccessibilityService.Callback() {
            @Override public void onProgress(String stage) {
                Log.d(TAG, "reply: " + stage);
                runOnUi(() -> suggestion.setText(stage));
            }
            @Override public void onResult(String reply, String transcript) {
                long dt = SystemClock.elapsedRealtime() - t0;
                Log.d(TAG, "reply: done in " + dt + "ms, " +
                        (reply == null ? 0 : reply.length()) + " chars");
                runOnUi(() -> {
                    lastReply = reply == null ? "" : reply;
                    suggestion.setText(lastReply.isEmpty() ? "No suggestion" : "Tap to insert:  " + lastReply);
                });
            }
            @Override public void onError(String message) {
                Log.e(TAG, "reply: error: " + message);
                runOnUi(() -> {
                    suggestion.setText("Reply error: " + message);
                    toast("Reply failed: " + message);
                });
            }
        });
    }

    private void runOnUi(Runnable r) { if (suggestion != null) suggestion.post(r); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    public void onDestroy() {
        recording = false;
        AudioRecord active = recorder;
        if (active != null) {
            try { active.stop(); } catch (Exception ignore) {}
            try { active.release(); } catch (Exception ignore) {}
            recorder = null;
        }
        Thread thread = recordingThread;
        if (thread != null) thread.interrupt();
        recordingThread = null;
        super.onDestroy();
    }

    // unused OnKeyboardActionListener members
    @Override public void onPress(int primaryCode) {}
    @Override public void onRelease(int primaryCode) {}
    @Override public void onText(CharSequence text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(text, 1);
    }
    @Override public void swipeLeft() {}
    @Override public void swipeRight() {}
    @Override public void swipeDown() {}
    @Override public void swipeUp() {}
}
