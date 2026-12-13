package com.hakim.multiplication;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Shows the multiplication game (assets/index.html) full screen and gives it
 * Arabic speech through the phone's own Text-to-Speech engine, because
 * Android WebView does not support the browser speechSynthesis API.
 */
public class MainActivity extends Activity implements TextToSpeech.OnInitListener {

    private WebView web;
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private volatile boolean ttsInitDone = false;
    private final List<Voice> arabicVoices = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Color.parseColor("#4F46E5"));
        }

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // keeps stars, progress and name
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);

        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new TtsBridge(), "AndroidTTS");

        tts = new TextToSpeech(this, this);

        web.loadUrl("file:///android_asset/index.html");
    }

    // ---------------- Text to Speech ----------------

    @Override
    public void onInit(int status) {
        ttsInitDone = true;
        if (status != TextToSpeech.SUCCESS) {
            ttsReady = false;
            notifyPageReady();
            return;
        }
        int r = tts.setLanguage(new Locale("ar"));
        ttsReady = r >= TextToSpeech.LANG_AVAILABLE;
        collectArabicVoices();

        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { finished(id, true); }
            @Override public void onError(String id) { finished(id, false); }
            @Override public void onError(String id, int errorCode) { finished(id, false); }
            @Override public void onStop(String id, boolean interrupted) { finished(id, false); }
        });
        notifyPageReady();
    }

    private void collectArabicVoices() {
        arabicVoices.clear();
        try {
            Set<Voice> all = tts.getVoices();
            if (all == null) return;
            List<Voice> local = new ArrayList<>();
            List<Voice> online = new ArrayList<>();
            for (Voice v : all) {
                if (v.getLocale() == null) continue;
                if (!"ar".equals(v.getLocale().getLanguage())) continue;
                Set<String> f = v.getFeatures();
                if (f != null && f.contains("notInstalled")) continue;
                if (v.isNetworkConnectionRequired()) online.add(v); else local.add(v);
            }
            arabicVoices.addAll(local);   // offline voices first
            arabicVoices.addAll(online);
        } catch (Exception ignored) { }
    }

    private void finished(String id, boolean ok) {
        callJs("window.__androidTtsDone && window.__androidTtsDone(" + JSONObject.quote(id) + "," + ok + ")");
    }

    private void notifyPageReady() {
        callJs("window.__androidTtsReady && window.__androidTtsReady()");
    }

    private void callJs(final String js) {
        if (web == null) return;
        web.post(new Runnable() {
            @Override public void run() {
                if (web != null) web.evaluateJavascript(js, null);
            }
        });
    }

    /** Methods the web page can call as window.AndroidTTS.xxx() */
    private class TtsBridge {

        @JavascriptInterface
        public boolean isReady() {
            return ttsReady;
        }

        @JavascriptInterface
        public String getVoices() {
            JSONArray arr = new JSONArray();
            try {
                int n = 1;
                for (Voice v : arabicVoices) {
                    JSONObject o = new JSONObject();
                    String country = v.getLocale().getDisplayCountry(new Locale("ar"));
                    String label = "صوت عربي " + n
                            + (country != null && country.length() > 0 ? " - " + country : "")
                            + (v.isNetworkConnectionRequired() ? " (يحتاج إنترنت)" : "");
                    o.put("name", label);
                    o.put("lang", v.getLocale().toLanguageTag());
                    o.put("voiceURI", v.getName());
                    o.put("localService", !v.isNetworkConnectionRequired());
                    o.put("default", n == 1);
                    arr.put(o);
                    n++;
                }
                if (arr.length() == 0 && ttsReady) {
                    JSONObject o = new JSONObject();
                    o.put("name", "الصوت العربي في الهاتف");
                    o.put("lang", "ar");
                    o.put("voiceURI", "default");
                    o.put("localService", true);
                    o.put("default", true);
                    arr.put(o);
                }
            } catch (Exception ignored) { }
            return arr.toString();
        }

        @JavascriptInterface
        public void speak(String text, float rate, String voiceId, String id) {
            if (tts == null || !ttsReady) {
                finished(id, false);
                return;
            }
            try {
                boolean voiceSet = false;
                if (voiceId != null && voiceId.length() > 0 && !"default".equals(voiceId)) {
                    for (Voice v : arabicVoices) {
                        if (v.getName().equals(voiceId)) {
                            tts.setVoice(v);
                            voiceSet = true;
                            break;
                        }
                    }
                }
                if (!voiceSet) tts.setLanguage(new Locale("ar"));
                tts.setSpeechRate(Math.max(0.5f, Math.min(2f, rate)));
                tts.setPitch(1.05f);
                Bundle params = new Bundle();
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, id);
            } catch (Exception e) {
                finished(id, false);
            }
        }

        @JavascriptInterface
        public void stop() {
            try { if (tts != null) tts.stop(); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void installArabicData() {
            try {
                Intent i = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                openTtsSettings();
            }
        }

        @JavascriptInterface
        public void openTtsSettings() {
            try {
                Intent i = new Intent("com.android.settings.TTS_SETTINGS");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_SETTINGS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) { }
            }
        }
    }

    // ---------------- Lifecycle ----------------

    @Override
    protected void onResume() {
        super.onResume();
        // The child may have just installed the Arabic voice from settings
        if (tts != null && ttsInitDone) {
            int r = tts.setLanguage(new Locale("ar"));
            boolean nowReady = r >= TextToSpeech.LANG_AVAILABLE;
            if (nowReady != ttsReady || arabicVoices.isEmpty()) {
                ttsReady = nowReady;
                collectArabicVoices();
                notifyPageReady();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { if (tts != null) tts.stop(); } catch (Exception ignored) { }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
