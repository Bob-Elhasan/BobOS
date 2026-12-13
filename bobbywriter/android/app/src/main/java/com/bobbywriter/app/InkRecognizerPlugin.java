package com.bobbywriter.app;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.mlkit.common.MlKitException;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.vision.digitalink.DigitalInkRecognition;
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel;
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier;
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer;
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions;
import com.google.mlkit.vision.digitalink.Ink;
import com.google.mlkit.vision.digitalink.RecognitionResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;

/**
 * On-device handwriting recognition with Google ML Kit Digital Ink. It reads
 * pen strokes (points and timing), not a picture, so it handles real
 * handwriting in English and Arabic. Each language model is downloaded once
 * (roughly 20 MB) and then works offline.
 *
 * recognize({ lang, lines }) where lines is [line][stroke][x0, y0, t0, x1, y1, t1, ...]
 * resolves { lines: [text per line] }.
 */
@CapacitorPlugin(name = "InkRecognizer")
public class InkRecognizerPlugin extends Plugin {

    private final Map<String, DigitalInkRecognizer> recognizers = new HashMap<>();

    private DigitalInkRecognitionModel model(PluginCall call) {
        String tag = call.getString("lang", "en-US");
        DigitalInkRecognitionModelIdentifier id;
        try {
            id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag);
        } catch (MlKitException e) {
            call.reject("No handwriting model for " + tag + ": " + e.getMessage());
            return null;
        }
        if (id == null) {
            call.reject("No handwriting model for " + tag);
            return null;
        }
        return DigitalInkRecognitionModel.builder(id).build();
    }

    @PluginMethod
    public void status(PluginCall call) {
        DigitalInkRecognitionModel m = model(call);
        if (m == null) return;
        RemoteModelManager.getInstance()
            .isModelDownloaded(m)
            .addOnSuccessListener(ok -> {
                JSObject r = new JSObject();
                r.put("downloaded", Boolean.TRUE.equals(ok));
                call.resolve(r);
            })
            .addOnFailureListener(e -> call.reject("Could not check the handwriting model: " + e.getMessage()));
    }

    @PluginMethod
    public void download(PluginCall call) {
        DigitalInkRecognitionModel m = model(call);
        if (m == null) return;
        RemoteModelManager.getInstance()
            .download(m, new DownloadConditions.Builder().build())
            .addOnSuccessListener(v -> call.resolve())
            .addOnFailureListener(e -> call.reject("Could not download the handwriting model: " + e.getMessage()));
    }

    @PluginMethod
    public void recognize(PluginCall call) {
        DigitalInkRecognitionModel m = model(call);
        if (m == null) return;
        String tag = call.getString("lang", "en-US");
        DigitalInkRecognizer rec = recognizers.get(tag);
        if (rec == null) {
            rec = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build());
            recognizers.put(tag, rec);
        }
        List<Ink> inks = new ArrayList<>();
        try {
            JSArray lines = call.getArray("lines", new JSArray());
            for (int i = 0; i < lines.length(); i++) {
                JSONArray strokes = lines.getJSONArray(i);
                Ink.Builder ink = Ink.builder();
                for (int j = 0; j < strokes.length(); j++) {
                    JSONArray pts = strokes.getJSONArray(j);
                    Ink.Stroke.Builder sb = Ink.Stroke.builder();
                    for (int k = 0; k + 2 < pts.length(); k += 3) {
                        sb.addPoint(Ink.Point.create((float) pts.getDouble(k), (float) pts.getDouble(k + 1), pts.getLong(k + 2)));
                    }
                    ink.addStroke(sb.build());
                }
                inks.add(ink.build());
            }
        } catch (JSONException e) {
            call.reject("Bad stroke data: " + e.getMessage());
            return;
        }
        List<String> out = new ArrayList<>();
        next(rec, inks, 0, out, call);
    }

    private void next(DigitalInkRecognizer rec, List<Ink> inks, int i, List<String> out, PluginCall call) {
        if (i >= inks.size()) {
            JSObject r = new JSObject();
            JSArray arr = new JSArray();
            for (String s : out) arr.put(s);
            r.put("lines", arr);
            call.resolve(r);
            return;
        }
        rec.recognize(inks.get(i))
            .addOnSuccessListener((RecognitionResult result) -> {
                out.add(result.getCandidates().isEmpty() ? "" : result.getCandidates().get(0).getText());
                next(rec, inks, i + 1, out, call);
            })
            .addOnFailureListener(e -> call.reject("Recognition failed: " + e.getMessage()));
    }

    @Override
    protected void handleOnDestroy() {
        for (DigitalInkRecognizer r : recognizers.values()) r.close();
        recognizers.clear();
    }
}
