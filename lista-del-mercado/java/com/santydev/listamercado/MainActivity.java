/*
 * Lista del Mercado - lista de compras con dictado por voz offline.
 * Copyright (C) 2026 Santydev
 *
 * Este programa es software libre: puedes redistribuirlo y/o modificarlo
 * bajo los términos de la GNU General Public License v3.0 publicada por
 * la Free Software Foundation. Se entrega SIN GARANTÍA alguna.
 * Ver el archivo LICENSE en la raíz del repositorio.
 */
package com.santydev.listamercado;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.View;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

public class MainActivity extends Activity {

    private static final int REQ_AUDIO = 4001;
    private static final int SAMPLE_RATE = 16000;
    private static final String MODEL_ASSET = "model";
    private static final String MODEL_DIR = "vosk-es-0.42";

    private WebView webView;

    // Reconocimiento offline (Vosk)
    private final Object modelLock = new Object();
    private volatile Model voskModel;
    private volatile boolean modelReady = false;
    private volatile boolean modelFailed = false;
    private volatile boolean voskRunning = false;
    private volatile boolean voskAbort = false;
    private volatile int voskGen = 0;
    private volatile AudioRecord audioRecord;

    // Respaldo: servicio de voz del sistema (Google)
    private SpeechRecognizer recognizer;
    private boolean listening = false;
    private boolean pendingStart = false;
    private String pendingLang = "es-VE";
    private boolean pendingInterim = true;
    private boolean pendingContinuous = false;
    private String currentLang = "es-VE";
    private boolean retriedLanguage = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);

        webView.setWebViewClient(new WebViewClient());
        // En Android 10 y anteriores con WebViews antiguos, el rasterizado
        // por hardware puede provocar cierres nativos (Skia/SwiftShader).
        // La capa software evita esa ruta y sobra para esta app.
        if (Build.VERSION.SDK_INT < 30) {
            webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }
        webView.addJavascriptInterface(new Bridge(), "AndroidSpeech");
        webView.loadUrl("file:///android_asset/index.html");

        prepareModelAsync();
    }

    private class Bridge {
        @JavascriptInterface
        public void start(final String lang, final boolean interim, final boolean continuous) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startRecognition(lang, interim, continuous);
                }
            });
        }

        @JavascriptInterface
        public void stop() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    stopRecognition();
                }
            });
        }

        @JavascriptInterface
        public void abort() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    abortRecognition();
                }
            });
        }

        @JavascriptInterface
        public void copy(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Lista del Mercado", text));
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------------
    // Modelo offline: se copia de assets a almacenamiento interno la
    // primera vez que se abre la app.
    // ------------------------------------------------------------------
    private void prepareModelAsync() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getFilesDir(), MODEL_DIR);
                    File marker = new File(dir, ".ready");
                    if (!marker.exists()) {
                        copyAssetDir(MODEL_ASSET, dir);
                        marker.createNewFile();
                    }
                    Model model = new Model(dir.getAbsolutePath());
                    synchronized (modelLock) {
                        voskModel = model;
                        modelReady = true;
                        modelLock.notifyAll();
                    }
                } catch (Throwable e) {
                    synchronized (modelLock) {
                        modelFailed = true;
                        modelLock.notifyAll();
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private void copyAssetDir(String assetPath, File dest) throws IOException {
        String[] children = getAssets().list(assetPath);
        if (children == null || children.length == 0) {
            File parent = dest.getParentFile();
            if (parent != null) parent.mkdirs();
            InputStream in = getAssets().open(assetPath);
            try {
                OutputStream out = new FileOutputStream(dest);
                try {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
        } else {
            dest.mkdirs();
            for (String child : children) {
                copyAssetDir(assetPath + "/" + child, new File(dest, child));
            }
        }
    }

    // ------------------------------------------------------------------
    // Permisos y arranque
    // ------------------------------------------------------------------
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_AUDIO) return;
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            startRecognition(pendingLang, pendingInterim, pendingContinuous);
        } else {
            pendingStart = false;
            dispatchError("not-allowed", "Permiso de micrófono denegado.");
            dispatchEnd();
        }
    }

    private void startRecognition(String lang, boolean interim, boolean continuous) {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = true;
            pendingLang = lang;
            pendingInterim = interim;
            pendingContinuous = continuous;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        pendingStart = false;

        stopVosk(false);
        abortAndroidSpeech();

        // Offline primero; si el modelo no se pudo cargar, se usa el
        // servicio de voz del sistema como respaldo.
        if (!modelFailed) {
            startVosk();
        } else {
            startAndroidSpeech(lang, interim, continuous);
        }
    }

    private void stopRecognition() {
        stopVosk(false);
        if (recognizer != null && listening) {
            try {
                recognizer.stopListening();
            } catch (Exception ignored) {
            }
        }
    }

    private void abortRecognition() {
        stopVosk(true);
        abortAndroidSpeech();
    }

    private void abortAndroidSpeech() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
        }
        if (listening) {
            listening = false;
            dispatchEnd();
        }
    }

    // ------------------------------------------------------------------
    // Motor offline (Vosk + AudioRecord)
    // ------------------------------------------------------------------
    private void startVosk() {
        final int gen = ++voskGen;
        voskAbort = false;
        voskRunning = true;

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                runVosk(gen);
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private void runVosk(int gen) {
        Recognizer rec = null;
        AudioRecord ar = null;
        boolean gotFinal = false;
        String lastPartial = "";

        try {
            dispatch(gen, "start", "{}");

            synchronized (modelLock) {
                long deadline = System.currentTimeMillis() + 60000L;
                while (voskRunning && !modelReady && !modelFailed) {
                    long left = deadline - System.currentTimeMillis();
                    if (left <= 0) break;
                    try {
                        modelLock.wait(left);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }

            if (!voskRunning) return;
            if (!modelReady) {
                dispatch(gen, "error", errorJson("service-not-allowed", "No se pudo cargar el modelo de voz offline."));
                return;
            }

            rec = new Recognizer(voskModel, SAMPLE_RATE);

            int minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 8192;
            final int bufSize = Math.max(minBuf, 4096);

            ar = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize * 2);

            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                dispatch(gen, "error", errorJson("audio-capture", "No se pudo inicializar el micrófono."));
                return;
            }

            audioRecord = ar;
            ar.startRecording();

            byte[] buffer = new byte[bufSize];

            while (voskRunning) {
                int n = ar.read(buffer, 0, buffer.length);
                if (n <= 0) {
                    if (n == AudioRecord.ERROR_INVALID_OPERATION || n == AudioRecord.ERROR_DEAD_OBJECT) break;
                    continue;
                }

                boolean end = rec.acceptWaveForm(buffer, n);

                String partial = extract(rec.getPartialResult(), "partial");
                if (!partial.isEmpty() && !partial.equals(lastPartial)) {
                    lastPartial = partial;
                    dispatchResult(gen, partial, false);
                }

                if (end) {
                    String text = extract(rec.getResult(), "text");
                    if (!text.isEmpty()) {
                        dispatchResult(gen, text, true);
                        gotFinal = true;
                        break;
                    }
                }
            }

            if (!gotFinal && !voskAbort) {
                String tail = extract(rec.getFinalResult(), "text");
                if (tail.isEmpty()) tail = lastPartial;
                if (!tail.isEmpty()) dispatchResult(gen, tail, true);
            }
        } catch (Throwable e) {
            dispatch(gen, "error", errorJson("audio-capture", String.valueOf(e.getMessage())));
        } finally {
            voskRunning = false;
            audioRecord = null;
            if (ar != null) {
                try {
                    ar.stop();
                } catch (Exception ignored) {
                }
                try {
                    ar.release();
                } catch (Exception ignored) {
                }
            }
            if (rec != null) {
                try {
                    rec.close();
                } catch (Exception ignored) {
                }
            }
            dispatchEnd(gen);
        }
    }

    private void stopVosk(boolean abort) {
        voskAbort = abort;
        voskRunning = false;
        AudioRecord ar = audioRecord;
        if (ar != null) {
            try {
                ar.stop();
            } catch (Exception ignored) {
            }
        }
        synchronized (modelLock) {
            modelLock.notifyAll();
        }
    }

    // ------------------------------------------------------------------
    // Respaldo: SpeechRecognizer del sistema
    // ------------------------------------------------------------------
    private void startAndroidSpeech(String lang, boolean interim, boolean continuous) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            dispatchError("service-not-allowed", "No hay reconocimiento de voz disponible.");
            dispatchEnd();
            return;
        }

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new AndroidListener());
        }

        if (listening) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
            listening = false;
        }

        currentLang = (lang == null || lang.isEmpty()) ? "es-VE" : lang;
        pendingInterim = interim;
        pendingContinuous = continuous;
        retriedLanguage = false;

        try {
            listening = true;
            recognizer.startListening(buildIntent(currentLang, interim, continuous));
        } catch (Exception e) {
            listening = false;
            dispatchError("not-allowed", String.valueOf(e.getMessage()));
            dispatchEnd();
        }
    }

    private Intent buildIntent(String lang, boolean interim, boolean continuous) {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, interim);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        if (continuous) {
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L);
        }
        return intent;
    }

    private class AndroidListener implements RecognitionListener {
        @Override
        public void onReadyForSpeech(Bundle params) {
            dispatch("start", "{}");
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onError(int error) {
            listening = false;
            String code = mapError(error);
            if ("language-not-supported".equals(code) && !retriedLanguage && currentLang.contains("-")) {
                retriedLanguage = true;
                currentLang = currentLang.substring(0, currentLang.indexOf('-')) + "-ES";
                try {
                    listening = true;
                    recognizer.startListening(buildIntent(currentLang, pendingInterim, pendingContinuous));
                    return;
                } catch (Exception ignored) {
                    listening = false;
                }
            }
            dispatchError(code, describeError(error));
            dispatchEnd();
        }

        @Override
        public void onResults(Bundle results) {
            listening = false;
            String text = join(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
            if (text.isEmpty()) {
                dispatchError("no-speech", "No se escuchó nada.");
            } else {
                dispatchResult(text, true);
            }
            dispatchEnd();
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
            String text = join(partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
            if (!text.isEmpty()) dispatchResult(text, false);
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    }

    private static String join(ArrayList<String> values) {
        if (values == null || values.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (v == null) continue;
            String t = v.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(t);
        }
        return sb.toString();
    }

    private static String extract(String json, String key) {
        if (json == null || json.isEmpty()) return "";
        try {
            return new JSONObject(json).optString(key, "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String mapError(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "audio-capture";
            case SpeechRecognizer.ERROR_CLIENT:
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "aborted";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "not-allowed";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
            case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS:
                return "network";
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "no-speech";
            case 12: // ERROR_LANGUAGE_NOT_SUPPORTED
            case 13: // ERROR_LANGUAGE_UNAVAILABLE
                return "language-not-supported";
            default:
                return "unknown";
        }
    }

    private static String describeError(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "Error de audio.";
            case SpeechRecognizer.ERROR_CLIENT:
                return "Error del cliente de voz.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "Sin permiso de micrófono.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "Sin conexión con el servicio de voz.";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "No se reconoció ninguna palabra.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "El reconocedor está ocupado.";
            case SpeechRecognizer.ERROR_SERVER:
                return "El servidor de voz respondió con error.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "No se detectó voz.";
            case 12:
                return "Idioma no soportado.";
            case 13:
                return "Idioma no disponible.";
            case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS:
                return "Demasiadas solicitudes.";
            default:
                return "Error de reconocimiento (" + error + ").";
        }
    }

    // ------------------------------------------------------------------
    // Puente JavaScript
    // ------------------------------------------------------------------
    private static String errorJson(String code, String message) {
        try {
            JSONObject o = new JSONObject();
            o.put("code", code);
            o.put("message", message == null ? "" : message);
            return o.toString();
        } catch (Exception e) {
            return "{\"code\":\"unknown\"}";
        }
    }

    private void dispatchResult(String text, boolean isFinal) {
        dispatchResult(voskGen, text, isFinal);
    }

    private void dispatchResult(int gen, String text, boolean isFinal) {
        try {
            JSONObject o = new JSONObject();
            o.put("text", text);
            o.put("isFinal", isFinal);
            dispatch(gen, "result", o.toString());
        } catch (Exception ignored) {
        }
    }

    private void dispatchError(String code, String message) {
        dispatch(voskGen, "error", errorJson(code, message));
    }

    private void dispatchEnd() {
        dispatchEnd(voskGen);
    }

    private void dispatchEnd(int gen) {
        dispatch(gen, "end", "{}");
    }

    private void dispatch(String type, String dataJson) {
        dispatch(voskGen, type, dataJson);
    }

    private void dispatch(final int gen, final String type, final String dataJson) {
        if (webView == null || gen != voskGen) return;
        final String js = "window.__speechEvent&&window.__speechEvent(" + JSONObject.quote(type) + "," + dataJson + ");";
        // evaluateJavascript SOLO puede ejecutarse en el hilo principal.
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (webView == null || gen != voskGen) return;
                try {
                    webView.evaluateJavascript(js, null);
                } catch (Exception ignored) {
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Ciclo de vida
    // ------------------------------------------------------------------
    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopVosk(false);
        abortAndroidSpeech();
    }

    @Override
    protected void onDestroy() {
        stopVosk(true);
        if (recognizer != null) {
            try {
                recognizer.cancel();
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
