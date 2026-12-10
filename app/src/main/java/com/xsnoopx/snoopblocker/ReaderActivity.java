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
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceResponse;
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
    private static final Pattern DOMAIN_PATTERN = Pattern.compile(
            "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}(?:/[^\\s<>\"']*)?",
            Pattern.CASE_INSENSITIVE);
    private static final String STATE_URL_INPUT = "reader_url_input";
    private static final String STATE_EMPTY_VISIBLE = "reader_empty_visible";

    private WebView web;
    private ProgressBar progress;
    private TextView titleView;
    private LinearLayout empty;
    private EditText urlInput;
    private LinearLayout errorBar;
    private TextView errorText;
    private String lastUrl;
    private String fixJs;
    private String wrappedFix;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(BG);
        window.setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        }
        buildUi();
        setupWebView();
        String intentUrl = extractUrl(getIntent());
        if (intentUrl != null) {
            loadUrl(intentUrl);
        } else if (savedInstanceState != null) {
            if (urlInput != null) {
                urlInput.setText(savedInstanceState.getString(STATE_URL_INPUT, ""));
            }
            boolean restored = web != null && web.restoreState(savedInstanceState) != null;
            if (restored && !savedInstanceState.getBoolean(STATE_EMPTY_VISIBLE, false)) {
                showWeb();
            } else {
                showEmpty();
            }
        } else {
            showEmpty();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                top = bars.top;
                bottom = Math.max(bars.bottom, ime.bottom);
                left = bars.left;
                right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        TextView back = text("\u2039", 30, TEXT, false);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setFocusable(true);
        back.setContentDescription("Voltar");
        back.setOnClickListener(v -> goBackOrFinish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        titleView = text("Leitor Snoop", 16, TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(titleView, titleLp);

        TextView reload = text("\u21bb", 22, ACCENT, false);
        reload.setGravity(Gravity.CENTER);
        reload.setClickable(true);
        reload.setFocusable(true);
        reload.setContentDescription("Recarregar página");
        reload.setOnClickListener(v -> reloadPage());
        bar.addView(reload, new LinearLayout.LayoutParams(dp(48), dp(48)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        errorBar = new LinearLayout(this);
        errorBar.setOrientation(LinearLayout.HORIZONTAL);
        errorBar.setGravity(Gravity.CENTER_VERTICAL);
        errorBar.setPadding(dp(12), dp(6), dp(8), dp(6));
        errorBar.setBackgroundColor(CARD);
        errorBar.setVisibility(View.GONE);
        root.addView(errorBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        errorText = text("", 13, TEXT, false);
        errorBar.addView(errorText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView retry = text("Tentar de novo", 13, ACCENT, true);
        retry.setGravity(Gravity.CENTER);
        retry.setMinHeight(dp(48));
        retry.setPadding(dp(12), 0, dp(12), 0);
        retry.setClickable(true);
        retry.setFocusable(true);
        retry.setContentDescription("Tentar abrir a página de novo");
        retry.setOnClickListener(v -> reloadPage());
        errorBar.addView(retry, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));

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
        urlInput.setMinHeight(dp(48));
        urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN)) {
                loadUrl(urlInput.getText().toString());
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.bottomMargin = dp(10);
        empty.addView(urlInput, inputLp);

        TextView open = text("Abrir link", 15, BG, true);
        open.setGravity(Gravity.CENTER);
        open.setBackground(rounded(ACCENT, 0, 12));
        open.setPadding(dp(16), dp(13), dp(16), dp(13));
        open.setMinHeight(dp(48));
        open.setClickable(true);
        open.setFocusable(true);
        open.setContentDescription("Abrir link");
        open.setOnClickListener(v -> loadUrl(urlInput.getText().toString()));
        empty.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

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

        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                Toast.makeText(this, "Downloads não são abertos no leitor.",
                        Toast.LENGTH_SHORT).show());

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("https".equalsIgnoreCase(scheme)) {
                    return false;
                }
                if ("http".equalsIgnoreCase(scheme)) {
                    Uri secure = uri.buildUpon().scheme("https").build();
                    if (isHttpsUrl(secure.toString())) {
                        view.loadUrl(secure.toString());
                    } else {
                        showError("Endereço inseguro bloqueado.");
                    }
                    return true;
                }
                if (!request.hasGesture() || !isAllowedExternalScheme(scheme)) {
                    Toast.makeText(ReaderActivity.this,
                            "Link externo bloqueado.", Toast.LENGTH_SHORT).show();
                    return true;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception e) {
                    Toast.makeText(ReaderActivity.this,
                            "Nenhum aplicativo pode abrir este link.", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                lastUrl = url;
                hideError();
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
                    progress.setVisibility(View.GONE);
                    showError("Não foi possível abrir a página.");
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse errorResponse) {
                if (request.isForMainFrame() && errorResponse.getStatusCode() >= 400) {
                    showError("A página respondeu com erro "
                            + errorResponse.getStatusCode() + ".");
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                handler.cancel();
                progress.setVisibility(View.GONE);
                showError("Certificado de segurança inválido. Página bloqueada.");
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView webView,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                Toast.makeText(ReaderActivity.this,
                        "Envio de arquivos não é suportado no leitor.",
                        Toast.LENGTH_SHORT).show();
                return false;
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
                    return normalizeUrl(matcher.group());
                }
                Matcher domainMatcher = DOMAIN_PATTERN.matcher(text);
                if (domainMatcher.find()) {
                    return normalizeUrl(domainMatcher.group());
                }
            }
        }
        Uri data = intent.getData();
        if (data != null) {
            return normalizeUrl(data.toString());
        }
        return null;
    }

    private void loadUrl(String raw) {
        String url = normalizeUrl(raw);
        if (!isHttpsUrl(url)) {
            Toast.makeText(this, "Link inválido. Use um endereço https ou um domínio.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        lastUrl = url;
        hideError();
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

    private String normalizeUrl(String raw) {
        String value = trimUrl(raw);
        if (TextUtils.isEmpty(value) || value.contains(" ")) return null;
        String lower = value.toLowerCase();
        if (lower.startsWith("http://")) {
            value = "https://" + value.substring(7);
        } else if (!lower.contains("://")) {
            value = "https://" + value;
        }
        return isHttpsUrl(value) ? value : null;
    }

    private boolean isHttpsUrl(String url) {
        if (TextUtils.isEmpty(url)) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && !TextUtils.isEmpty(host)
                    && host.contains(".")
                    && TextUtils.isEmpty(uri.getUserInfo());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isAllowedExternalScheme(String scheme) {
        return "mailto".equalsIgnoreCase(scheme)
                || "tel".equalsIgnoreCase(scheme)
                || "sms".equalsIgnoreCase(scheme)
                || "smsto".equalsIgnoreCase(scheme)
                || "geo".equalsIgnoreCase(scheme)
                || "market".equalsIgnoreCase(scheme);
    }

    private void reloadPage() {
        if (web == null) return;
        hideError();
        String current = web.getUrl();
        if (!TextUtils.isEmpty(current) && !"about:blank".equals(current)) {
            progress.setVisibility(View.VISIBLE);
            web.reload();
        } else if (!TextUtils.isEmpty(lastUrl)) {
            loadUrl(lastUrl);
        } else {
            showEmpty();
            Toast.makeText(this, "Cole um link para abrir.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showError(String message) {
        if (errorText != null) errorText.setText(message);
        if (errorBar != null) errorBar.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        if (errorBar != null) errorBar.setVisibility(View.GONE);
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
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
        if (urlInput != null) {
            outState.putString(STATE_URL_INPUT, urlInput.getText().toString());
        }
        outState.putBoolean(STATE_EMPTY_VISIBLE,
                empty != null && empty.getVisibility() == View.VISIBLE);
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
            web.stopLoading();
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.removeAllViews();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
