package com.xsnoopx.snoopblocker;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leitor simples para páginas que montam um muro de anti-adblock em JavaScript.
 *
 * O bloqueio de anúncios do Snoop é por DNS, então ele não consegue impedir que
 * uma página crie o próprio overlay. Este leitor carrega a página em um WebView
 * e injeta o neutralizador do Xerife Tech (assets/xerifetech.js) antes da
 * primeira interação; o DNS continua bloqueando os anúncios de verdade.
 */
public class ReaderActivity extends Activity {
    private static final int BG = Color.parseColor("#0E0A15");
    private static final int CARD = Color.parseColor("#191126");
    private static final int BORDER = Color.parseColor("#35264D");
    private static final int TEXT = Color.parseColor("#F4EEFF");
    private static final int MUTED = Color.parseColor("#A99ABF");
    private static final int ACCENT = Color.parseColor("#B57BFF");

    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final String TRAILING = ".,;:!?)]}'\"";

    private WebView web;
    private ProgressBar progress;
    private TextView titleView;
    private LinearLayout empty;
    private EditText urlInput;
    private String fixJs;
    private String wrappedFix;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        buildUi();
        setupWebView();
        handleIntent(getIntent());
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        TextView back = text("\u2039", 30, TEXT, false);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> goBackOrFinish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        titleView = text("Leitor Snoop", 16, TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(titleView, titleLp);

        TextView reload = text("\u21bb", 22, ACCENT, false);
        reload.setGravity(Gravity.CENTER);
        reload.setOnClickListener(v -> {
            if (web != null) web.reload();
        });
        bar.addView(reload, new LinearLayout.LayoutParams(dp(44), dp(44)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        web = new WebView(this);
        web.setBackgroundColor(BG);
        content.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        empty.setBackgroundColor(BG);
        empty.setVisibility(View.GONE);
        content.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView heading = text("Leitor Snoop", 26, TEXT, true);
        heading.setGravity(Gravity.CENTER);
        empty.addView(heading);

        TextView help = text(
                "Abra uma página com anti-adblock sem o aviso vermelho. " +
                        "A proteção DNS continua bloqueando os anúncios de verdade.",
                14, MUTED, false);
        help.setGravity(Gravity.CENTER);
        help.setLineSpacing(dp(4), 1f);
        help.setPadding(0, dp(10), 0, dp(22));
        empty.addView(help);

        urlInput = new EditText(this);
        urlInput.setHint("Cole o link da página");
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setTextColor(TEXT);
        urlInput.setHintTextColor(MUTED);
        urlInput.setTextSize(14);
        urlInput.setBackground(rounded(CARD, BORDER, 12));
        urlInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.bottomMargin = dp(10);
        empty.addView(urlInput, inputLp);

        TextView open = text("Abrir link", 15, BG, true);
        open.setGravity(Gravity.CENTER);
        open.setBackground(rounded(ACCENT, 0, 12));
        open.setPadding(dp(16), dp(13), dp(16), dp(13));
        open.setOnClickListener(v -> loadUrl(urlInput.getText().toString()));
        empty.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView xerife = text("Abrir o Xerife Tech", 13, ACCENT, true);
        xerife.setGravity(Gravity.CENTER);
        xerife.setPadding(0, dp(16), 0, 0);
        xerife.setOnClickListener(v -> loadUrl("https://xerifetech.com/"));
        empty.addView(xerife);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSafeBrowsingEnabled(true);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, false);
        WebView.setWebContentsDebuggingEnabled(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progress.setVisibility(View.VISIBLE);
                progress.setProgress(5);
                injectFix();
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                injectFix();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                injectFix();
                progress.setVisibility(View.GONE);
                if (!TextUtils.isEmpty(view.getTitle())) {
                    titleView.setText(view.getTitle());
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    Toast.makeText(ReaderActivity.this,
                            "Não foi possível abrir a página.", Toast.LENGTH_SHORT).show();
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (!TextUtils.isEmpty(title)) {
                    titleView.setText(title);
                }
            }
        });
    }

    private void injectFix() {
        if (web == null) return;
        if (fixJs == null) {
            String asset = BuildConfig.DEBUG ? "xerifetech-test.js" : "xerifetech.js";
            fixJs = readAsset(asset);
            if (fixJs == null && BuildConfig.DEBUG) {
                fixJs = readAsset("xerifetech.js");
            }
        }
        if (fixJs == null) return;
        if (wrappedFix == null) {
            wrappedFix = "(function(){" +
                    "if(window.__snoopXerife)return;" +
                    "function __snoopFix(){if(window.__snoopXerife)return;" + fixJs + "}" +
                    "if(document.head){__snoopFix();}" +
                    "else{document.addEventListener('DOMContentLoaded',__snoopFix,{once:true});}" +
                    "})();";
        }
        try {
            web.evaluateJavascript(wrappedFix, null);
        } catch (Exception ignored) {
        }
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private void handleIntent(Intent intent) {
        String url = extractUrl(intent);
        if (url == null) {
            showEmpty();
            return;
        }
        loadUrl(url);
    }

    private String extractUrl(Intent intent) {
        if (intent == null) return null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (TextUtils.isEmpty(text)) {
                text = intent.getStringExtra(Intent.EXTRA_SUBJECT);
            }
            if (!TextUtils.isEmpty(text)) {
                Matcher matcher = URL_PATTERN.matcher(text);
                if (matcher.find()) {
                    return trimUrl(matcher.group());
                }
            }
        }
        Uri data = intent.getData();
        if (data != null && isHttpUrl(data.toString())) {
            return data.toString();
        }
        return null;
    }

    private void loadUrl(String raw) {
        String url = trimUrl(raw);
        if (!isHttpUrl(url)) {
            Toast.makeText(this, "Link inválido. Use um endereço http ou https.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        hideKeyboard();
        if (urlInput != null) urlInput.clearFocus();
        showWeb();
        if (web != null) {
            web.loadUrl(url);
        }
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
        focus.clearFocus();
    }

    private void showEmpty() {
        if (empty != null) empty.setVisibility(View.VISIBLE);
        if (web != null) web.setVisibility(View.GONE);
    }

    private void showWeb() {
        if (empty != null) empty.setVisibility(View.GONE);
        if (web != null) web.setVisibility(View.VISIBLE);
    }

    private boolean isHttpUrl(String url) {
        if (TextUtils.isEmpty(url)) return false;
        try {
            Uri uri = Uri.parse(url);
            String scheme = uri.getScheme();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && !TextUtils.isEmpty(uri.getHost());
        } catch (Exception e) {
            return false;
        }
    }

    private String trimUrl(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        while (value.length() > 0 && TRAILING.indexOf(value.charAt(value.length() - 1)) >= 0) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setIncludeFontPadding(false);
        return view;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void goBackOrFinish() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            finish();
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        goBackOrFinish();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String url = extractUrl(intent);
        if (url != null) loadUrl(url);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
