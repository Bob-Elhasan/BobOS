package com.bobbywriter.app;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(PenPlugin.class);
        registerPlugin(InkRecognizerPlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
    }

    // Pencil gestures that arrive as keys or stylus buttons go to PenPlugin first.

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        PenPlugin pen = PenPlugin.instance;
        if (pen != null && pen.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        PenPlugin pen = PenPlugin.instance;
        if (pen != null) pen.onMotion(event);
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        PenPlugin pen = PenPlugin.instance;
        if (pen != null) pen.onMotion(event);
        return super.dispatchGenericMotionEvent(event);
    }
}
