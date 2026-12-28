package net.chrislail.mass;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {

    static final String MASS_URL = "http://192.168.1.229:8000";

    // Wider virtual viewport so MASS zooms out to fit the TV screen.
    // 2880 = 1920 × 1.5 → renders content at ~67% of full size (1/3 reduction).
    // TODO: tune this value once real branding/layout is finalised.
    private static final String VIEWPORT = "width=2880,initial-scale=1";

    private WebView webView;
    private View splash;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_FULLSCREEN |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );

        FrameLayout root = new FrameLayout(this);

        // --- WebView ---
        webView = new WebView(this);
        webView.setBackgroundColor(0xFF0a0a0a);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {

            // Intercept the HTML before the browser parses it and inject the
            // TV viewport. This runs on a background thread — no UI calls here.
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view,
                                                              WebResourceRequest request) {
                String path = request.getUrl().getPath();
                if ("/".equals(path) || "".equals(path) || "/index.html".equals(path)) {
                    try {
                        HttpURLConnection conn = (HttpURLConnection)
                            new URL(request.getUrl().toString()).openConnection();
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(10000);
                        InputStream raw = conn.getInputStream();
                        String html = new String(readAll(raw), StandardCharsets.UTF_8);
                        raw.close();
                        html = html.replace("width=device-width,initial-scale=1", VIEWPORT);
                        byte[] body = html.getBytes(StandardCharsets.UTF_8);
                        return new WebResourceResponse("text/html", "utf-8",
                            new ByteArrayInputStream(body));
                    } catch (Exception ignored) {
                        return null; // fall through to normal load on error
                    }
                }
                return null;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                splash.animate().alpha(0f).setDuration(500)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator a) {
                            splash.setVisibility(View.GONE);
                        }
                    });
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req,
                                        WebResourceError err) {
                if (req.isForMainFrame()) {
                    view.loadData(
                        "<body style='background:#0a0a0a;color:#666;font:36px sans-serif;" +
                        "display:flex;align-items:center;justify-content:center;" +
                        "height:100vh;margin:0;text-align:center'>" +
                        "Cannot reach server<br><small style='font-size:24px'>" +
                        err.getDescription() + "</small></body>",
                        "text/html", "utf-8");
                }
            }
        });

        root.addView(webView, matchParent());

        // --- Splash / rebrand placeholder ---
        splash = buildSplash();
        root.addView(splash, matchParent());

        setContentView(root);

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
            splash.setVisibility(View.GONE);
        } else {
            webView.loadUrl(MASS_URL);
        }
    }

    private View buildSplash() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xFF0a0a0a);

        // ---- TODO: replace with real logo/brand asset ----
        TextView name = new TextView(this);
        name.setText("APP NAME");           // ← swap for real brand
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 56);
        name.setAlpha(0.25f);               // very subtle until branded
        name.setLetterSpacing(0.25f);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        frame.addView(name, lp);
        // --------------------------------------------------

        return frame;
    }

    // ---- helpers ----

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
        return buf.toByteArray();
    }

    // ---- key handling ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            event.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY ||
            event.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                webView.evaluateJavascript(
                    "document.dispatchEvent(new KeyboardEvent('keydown'," +
                    "{key:'MediaPlayPause',bubbles:true,cancelable:true}))", null);
            }
            return true;
        }
        if (webView != null && webView.dispatchKeyEvent(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        webView.evaluateJavascript(
            "document.dispatchEvent(new KeyboardEvent('keydown'," +
            "{key:'Escape',bubbles:true,cancelable:true}))", null);
    }

    // ---- lifecycle ----

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        webView.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.resumeTimers();
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_FULLSCREEN |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );
    }

    @Override
    protected void onPause() {
        super.onPause();
        webView.pauseTimers();
    }
}
