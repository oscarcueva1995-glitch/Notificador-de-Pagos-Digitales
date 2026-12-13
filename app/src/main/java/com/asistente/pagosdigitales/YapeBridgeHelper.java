package com.asistente.pagosdigitales;

import android.annotation.SuppressLint;
import android.content.Context;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONException;
import org.json.JSONObject;

public class YapeBridgeHelper {
    private final YapeQueueStorage storage;
    private final WebView webView;
    private final String urlPuente = "https://backend-yape-pago.infinityfree.me/enviar_pago.php";
    private boolean puenteListo = false;
    private boolean enviando = false;

    public YapeBridgeHelper(Context context, WebView webView) {
        this.storage = new YapeQueueStorage(context);
        this.webView = webView;
        configurarWebView();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configurarWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        // Omitir la página de verificación de seguridad (Cookie __test=1) de InfinityFree
        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);
        cookieManager.setCookie("https://backend-yape-pago.infinityfree.me", "__test=1");

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                puenteListo = true;
                enviando = false;
                procesarSiguiente();
            }
        });
        webView.loadUrl(urlPuente);
    }

    public void encolarYProcesar(String notificacion, String remitente, String monto) {
        storage.encolar(notificacion, remitente, monto);
        if (puenteListo) {
            procesarSiguiente();
        } else {
            webView.post(() -> webView.loadUrl(urlPuente));
        }
    }

    public void procesarSiguiente() {
        if (enviando) return;
        JSONObject primero = storage.obtenerPrimero();
        if (primero == null) return;

        String notifJs = JSONObject.quote(primero.optString("notificacion", ""));
        String remJs = JSONObject.quote(primero.optString("remitente", ""));
        String montoJs = JSONObject.quote(primero.optString("monto", ""));

        enviando = true;
        String js = "enviarNotificacionYape(" + notifJs + ", " + remJs + ", " + montoJs + ");";
        webView.post(() -> webView.evaluateJavascript(js, null));
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void onPuenteListo() {
            webView.post(() -> {
                puenteListo = true;
                enviando = false;
                procesarSiguiente();
            });
        }

        @JavascriptInterface
        public void onResultadoEnvio(String respuestaJson) {
            webView.post(() -> {
                enviando = false;
                try {
                    JSONObject obj = new JSONObject(respuestaJson);
                    String status = obj.optString("status", "");
                    if ("success".equals(status) || "ignored".equals(status)) {
                        storage.eliminarPrimero();
                        procesarSiguiente();
                    }
                } catch (Exception ignored) {}
            });
        }
    }
}
