package com.echokey;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView statusText;
    private TextView modelsText;
    private Button prepareButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.load(this);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        modelsText = findViewById(R.id.modelsText);
        prepareButton = findViewById(R.id.btnPrepareAI);

        Button btnKeyboard = findViewById(R.id.btnKeyboard);
        Button btnSwitch = findViewById(R.id.btnSwitch);
        Button btnMic = findViewById(R.id.btnMic);
        Button btnAccessibility = findViewById(R.id.btnAccessibility);
        Button btnSavePersona = findViewById(R.id.btnSavePersona);
        Button btnTextModel = findViewById(R.id.btnTextModel);
        EditText persona = findViewById(R.id.personaEdit);
        persona.setText(Prefs.persona(this));

        btnKeyboard.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        btnSwitch.setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showInputMethodPicker();
        });
        btnMic.setOnClickListener(v ->
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7));
        btnAccessibility.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        btnSavePersona.setOnClickListener(v -> {
            Prefs.setPersona(this, persona.getText().toString().trim());
            toast("Style saved");
        });
        btnTextModel.setOnClickListener(v -> pickTextModel());
        prepareButton.setOnClickListener(v -> prepareLocalAI());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatus() {
        boolean kb = isKeyboardEnabled();
        boolean acc = isAccessibilityOn();
        String replySupport = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? "reply " + tick(acc)
                : "reply needs Android 11+";
        statusText.setText(
                "keyboard " + tick(kb) + "   " + replySupport + "\n" + EchoAI.statusText());
        String id = Prefs.textModelId(this);
        modelsText.setText(
                "Reply: " + EchoAI.modelLabel(id) +
                "\nVoice: Whisper Tiny · RunAnywhere/Sherpa" +
                "\nRuns entirely on this Android device");
        prepareButton.setText(
                EchoAI.isTextReady() && EchoAI.isSpeechReady()
                        ? "Local AI ready ✓"
                        : "Prepare local AI");
        prepareButton.setEnabled(!(EchoAI.isTextReady() && EchoAI.isSpeechReady()));
    }

    private void prepareLocalAI() {
        prepareButton.setEnabled(false);
        prepareButton.setText("Preparing…");
        EchoAI.prepare(new EchoAI.ReadyCb() {
            @Override
            public void progress(int pct, String stage) {
                ui.post(() -> {
                    statusText.setText(stage);
                    prepareButton.setText(stage + "  " + pct + "%");
                });
            }

            @Override
            public void ready() {
                ui.post(() -> {
                    toast("Local AI is ready");
                    refreshStatus();
                });
            }

            @Override
            public void failed(String err) {
                ui.post(() -> {
                    prepareButton.setEnabled(true);
                    prepareButton.setText("Retry local AI setup");
                    statusText.setText("Setup failed: " + err);
                    toast("Setup failed: " + err);
                });
            }
        });
    }

    private void pickTextModel() {
        String[] ids = EchoAI.modelIds();
        String[] labels = EchoAI.modelLabels();
        String selected = Prefs.textModelId(this);
        int checked = 0;
        for (int i = 0; i < ids.length; i++) if (ids[i].equals(selected)) checked = i;
        final int selectedIndex = checked;

        new AlertDialog.Builder(this)
                .setTitle("On-device reply model")
                .setSingleChoiceItems(labels, selectedIndex, (dialog, which) -> {
                    EchoAI.selectTextModel(ids[which]);
                    dialog.dismiss();
                    refreshStatus();
                    toast("Selected " + labels[which]);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean isKeyboardEnabled() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
            if (imi.getPackageName().equals(getPackageName())) return true;
        }
        return false;
    }

    private boolean isAccessibilityOn() {
        AccessibilityManager am =
                (AccessibilityManager) getSystemService(Context.ACCESSIBILITY_SERVICE);
        String flat = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return am.isEnabled() && flat != null && flat.contains(getPackageName());
    }

    private String tick(boolean ok) {
        return ok ? "✓" : "✗";
    }

    private void toast(String value) {
        Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
    }
}
