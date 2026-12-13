package com.bobbywriter.app;

import android.content.Context;
import android.util.Log;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.mlkit.common.MlKitException;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.common.sdkinternal.MlKitContext;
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

    @Override
    public void load() {
        try {
            MlKitContext.initializeIfNeeded(getContext());
        } catch (Throwable t) {
            Log.w("BobbyWriter", "ML Kit init failed", t);
        }
    }

    /** A model manager, or a clear error instead of a crash. */
    private static RemoteModelManager manager(Context ctx) {
        MlKitContext.initializeIfNeeded(ctx);
        RemoteModelManager m = RemoteModelManager.getInstance();
        if (m == null) throw new IllegalStateException("ML Kit did not start on this device");
        return m;
    }

    private static String why(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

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
        try {
            statusInner(call);
        } catch (Throwable t) {
            call.reject("Handwriting reader unavailable: " + why(t));
        }
    }

    private void statusInner(PluginCall call) {
        DigitalInkRecognitionModel m = model(call);
        if (m == null) return;
        manager(getContext())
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
        try {
            downloadInner(call);
        } catch (Throwable t) {
            call.reject("Could not download the handwriting model: " + why(t));
        }
    }

    private void downloadInner(PluginCall call) {
        DigitalInkRecognitionModel m = model(call);
        if (m == null) return;
        manager(getContext())
            .download(m, new DownloadConditions.Builder().build())
            .addOnSuccessListener(v -> call.resolve())
            .addOnFailureListener(e -> call.reject("Could not download the handwriting model: " + e.getMessage()));
    }

    @PluginMethod
    public void recognize(PluginCall call) {
        try {
            recognizeInner(call);
        } catch (Throwable t) {
            call.reject("Recognition failed: " + why(t));
        }
    }

    private void recognizeInner(PluginCall call) {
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
                try {
                    out.add(result.getCandidates().isEmpty() ? "" : result.getCandidates().get(0).getText());
                    next(rec, inks, i + 1, out, call);
                } catch (Throwable t) {
                    call.reject("Recognition failed: " + why(t));
                }
            })
            .addOnFailureListener(e -> call.reject("Recognition failed: " + e.getMessage()));
    }

    /**
     * CI self-test (launched with --ez bw_selftest true): download the English
     * model and read one stroke, logging "BW-SELFTEST ..." for the smoke test.
     */
    static void selfTest(Context ctx) {
        final String tag = "BW-SELFTEST";
        try {
            DigitalInkRecognitionModel m = DigitalInkRecognitionModel.builder(DigitalInkRecognitionModelIdentifier.fromLanguageTag("en-US")).build();
            Log.i(tag, "START");
            manager(ctx).download(m, new DownloadConditions.Builder().build())
                .addOnSuccessListener(v -> {
                    try {
                        Log.i(tag, "DOWNLOADED");
                        DigitalInkRecognizer rec = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build());
                        Ink.Stroke.Builder sb = Ink.Stroke.builder();
                        // A lowercase "l": one straight downward stroke.
                        for (int k = 0; k <= 20; k++) sb.addPoint(Ink.Point.create(100f, 50f + k * 5f, k * 10L));
                        rec.recognize(Ink.builder().addStroke(sb.build()).build())
                            .addOnSuccessListener(r -> Log.i(tag, "OK candidates=" + r.getCandidates().size()
                                + (r.getCandidates().isEmpty() ? "" : " top=" + r.getCandidates().get(0).getText())))
                            .addOnFailureListener(e -> Log.e(tag, "FAIL recognize " + why(e)));
                    } catch (Throwable t) {
                        Log.e(tag, "CRASH " + why(t), t);
                    }
                })
                .addOnFailureListener(e -> Log.e(tag, "FAIL download " + why(e)));
        } catch (Throwable t) {
            Log.e(tag, "CRASH " + why(t), t);
        }
    }

    @Override
    protected void handleOnDestroy() {
        for (DigitalInkRecognizer r : recognizers.values()) r.close();
        recognizers.clear();
    }
}
