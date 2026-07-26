package com.echokey;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Bundled on-device OCR used to turn chat screenshots into an LLM transcript. */
final class LocalOcr {
    private static final TextRecognizer RECOGNIZER =
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

    private LocalOcr() {}

    static String readChat(Bitmap bitmap) throws Exception {
        Text result = Tasks.await(RECOGNIZER.process(InputImage.fromBitmap(bitmap, 0)));
        List<Line> lines = new ArrayList<>();
        for (Text.TextBlock block : result.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                Rect box = line.getBoundingBox();
                String value = line.getText().trim();
                if (box != null && !value.isEmpty()) lines.add(new Line(box, value));
            }
        }
        lines.sort(Comparator
                .comparingInt((Line line) -> line.box.top)
                .thenComparingInt(line -> line.box.left));

        StringBuilder transcript = new StringBuilder();
        for (Line line : lines) {
            // Most chat apps place sent bubbles on the right and received
            // bubbles on the left. The generation prompt treats this as a hint.
            String speaker = line.box.centerX() > bitmap.getWidth() * 0.55f
                    ? "Me"
                    : "Them";
            transcript.append(speaker).append(": ").append(line.text).append('\n');
        }
        return transcript.toString().trim();
    }

    private static final class Line {
        final Rect box;
        final String text;

        Line(Rect box, String text) {
            this.box = box;
            this.text = text;
        }
    }
}
