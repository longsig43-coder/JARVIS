package com.example.jarvis;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private TextToSpeech tts;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        tts = new TextToSpeech(this, status -> {});
    }

    @Override protected void onDestroy() { tts.shutdown(); web.destroy(); super.onDestroy(); }

    private void js(final String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1 && res == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) js("onVoice(" + JSONObject.quote(r.get(0)) + ")");
        }
    }

    class Bridge {
        /* API keys are only ever sent to these hosts. */
        @JavascriptInterface public void request(final int id, final String url, final String key, final String body) {
            new Thread(() -> {
                int status = 0;
                String text = "";
                try {
                    URL u = new URL(url);
                    List<String> hosts = Arrays.asList("generativelanguage.googleapis.com", "api.groq.com", "openrouter.ai");
                    if (!u.getProtocol().equals("https") || !hosts.contains(u.getHost())) throw new IOException("blocked host");
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setInstanceFollowRedirects(false);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(90000);
                    c.setRequestProperty("Authorization", "Bearer " + key);
                    if (!body.isEmpty()) {
                        c.setDoOutput(true);
                        c.setRequestProperty("Content-Type", "application/json");
                        try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
                    }
                    status = c.getResponseCode();
                    InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
                    if (in != null) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                        in.close();
                        text = out.toString("UTF-8");
                    }
                } catch (Exception e) {
                    text = String.valueOf(e.getMessage());
                }
                js("onResponse(" + id + "," + status + "," + JSONObject.quote(text) + ")");
            }).start();
        }

        @JavascriptInterface public void listen() {
            runOnUiThread(() -> {
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ja-JP");
                try { startActivityForResult(i, 1); }
                catch (ActivityNotFoundException e) { Toast.makeText(MainActivity.this, "音声認識が使えません", Toast.LENGTH_LONG).show(); }
            });
        }

        @JavascriptInterface public void speak(String text) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
        }

        @JavascriptInterface public void stopSpeaking() { tts.stop(); }

        @JavascriptInterface public void copy(String text) {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("code", text));
        }

        /* Generated HTML runs in a separate WebView that has no access to this bridge. */
        @JavascriptInterface public void preview(final String html) {
            runOnUiThread(() -> {
                Dialog d = new Dialog(MainActivity.this, android.R.style.Theme_Material_Light_NoActionBar);
                WebView w = new WebView(MainActivity.this);
                w.getSettings().setJavaScriptEnabled(true);
                w.getSettings().setAllowFileAccess(false);
                w.getSettings().setAllowContentAccess(false);
                w.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                d.setContentView(w);
                d.setOnDismissListener(x -> w.destroy());
                d.show();
            });
        }
    }
}
