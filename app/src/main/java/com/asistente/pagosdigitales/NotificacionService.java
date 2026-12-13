package com.asistente.pagosdigitales;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

public class NotificacionService extends NotificationListenerService implements TextToSpeech.OnInitListener {
    private TextToSpeech tts;
    private boolean isReady = false;
    private String mensajePendiente = null;
    private static final String CHANNEL_ID = "notification_channel_gen";
    private static final String TAG = "NOTIF_APP";

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Servicio Creado. Iniciando TTS...");
        tts = new TextToSpeech(this, this);
        crearCanalNotificacion();
        iniciarForeground();
    }

    private void crearCanalNotificacion() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.notif_canal_nombre), NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void iniciarForeground() {
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notif_titulo))
                .setContentText(getString(R.string.notif_texto))
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setOngoing(true)
                .build();
        startForeground(1, notification);
    }

    public NotificacionService() {
        super();
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = tts.setLanguage(new Locale("es", "ES"));
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(new Locale("es"));
            }

            // Configurar género de voz (Hombre / Mujer) según preferencia
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                String tipoVoz = getSharedPreferences("app_prefs", MODE_PRIVATE).getString("voz_genero", "mujer");
                try {
                    for (android.speech.tts.Voice voice : tts.getVoices()) {
                        if (voice.getLocale() != null && voice.getLocale().getLanguage().startsWith("es")) {
                            String name = voice.getName().toLowerCase();
                            if (tipoVoz.equals("hombre") && name.contains("male") && !name.contains("female")) {
                                tts.setVoice(voice);
                                break;
                            } else if (tipoVoz.equals("mujer") && (name.contains("female") || name.contains("mujer"))) {
                                tts.setVoice(voice);
                                break;
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error configurando género de voz: " + e.getMessage());
                }
            }

            // Configurar para que suene como asistente/voz
            AudioAttributes audioAttributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            tts.setAudioAttributes(audioAttributes);

            isReady = true;
            Log.d(TAG, "TTS listo para hablar.");
            
            if (mensajePendiente != null) {
                hablar(mensajePendiente);
                mensajePendiente = null;
            }
        } else {
            Log.e(TAG, "Error al iniciar el motor TTS.");
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        String packageName = sbn.getPackageName().toLowerCase();
        
        Bundle extras = sbn.getNotification().extras;
        String titulo = extras.getString(Notification.EXTRA_TITLE, "");
        CharSequence csTexto = extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence csBig = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        String cuerpo = csBig != null ? csBig.toString() : (csTexto != null ? csTexto.toString() : "");
        String contenidoCompleto = (titulo + " " + cuerpo).trim();
        String contenidoLower = contenidoCompleto.toLowerCase();

        Log.d(TAG, "Notificación de: " + packageName + " | Contenido: " + contenidoCompleto);

        boolean tienePalabrasPago = contenidoLower.contains("tarjeta de débito") ||
                                    contenidoLower.contains("recibiste un pago") ||
                                    contenidoLower.contains("te pagó") ||
                                    contenidoLower.contains("s/") ||
                                    contenidoLower.contains("s/.");

        if (tienePalabrasPago || packageName.contains("yape") || packageName.contains("bcp") || packageName.contains("sip") || packageName.contains("plin") || packageName.contains("pos")) {
            // Validar que la suscripción esté activa según el servidor y el tiempo local
            android.content.SharedPreferences prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
            boolean servidorActivo = prefs.getBoolean("suscripcion_activa_servidor", true);
            long fechaExpiracion = prefs.getLong("fecha_expiracion", 0);
            long ahora = System.currentTimeMillis();

            if (!servidorActivo || ahora >= fechaExpiracion) {
                Log.d(TAG, "Suscripción vencida o bloqueada por el servidor. Parlante silenciado.");
                return; // Prohibir sonido/voz si la suscripción ha expirado
            }

            if (!contenidoCompleto.isEmpty()) {
                Log.d(TAG, "¡Pago detectado y procesando!: " + contenidoCompleto);
                hablar(contenidoCompleto);

                // Enviar automáticamente por HTTP POST a Alwaysdata
                enviarAPHP(titulo, cuerpo);
            }
        }
    }

    private void hablar(String mensaje) {
        if (isReady && tts != null) {
            Log.d(TAG, "Hablando: " + mensaje);
            
            // Detener audio anterior y usar QUEUE_FLUSH para evitar acumulación de cola y fugas de memoria
            try {
                tts.stop();
            } catch (Exception e) {}

            // Ajustar tono (pitch) según género de voz seleccionado (Hombre / Mujer)
            String tipoVoz = getSharedPreferences("app_prefs", MODE_PRIVATE).getString("voz_genero", "mujer");
            if (tipoVoz.equals("hombre")) {
                tts.setPitch(0.75f); // Tono grave (Voz de hombre)
            } else {
                tts.setPitch(1.15f); // Tono agudo/claro (Voz de mujer)
            }

            // WakeLock para asegurar que el CPU no se duerma a mitad de la frase
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Notificador:HablarLock");
            wl.acquire(5000); // 5 segundos de energía extra
            
            tts.speak(mensaje, TextToSpeech.QUEUE_FLUSH, null, "MSG_ID");
        } else {
            Log.d(TAG, "TTS no listo. Guardando mensaje en cola.");
            mensajePendiente = mensaje;
            if (tts == null) tts = new TextToSpeech(this, this);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            if ("PROBAR_VOZ".equals(intent.getAction())) {
                new Handler(Looper.getMainLooper()).post(() -> 
                    Toast.makeText(getApplicationContext(), "Probando voz...", Toast.LENGTH_SHORT).show());
                hablar(getString(R.string.prueba_voz_texto));
            } else if ("REINICIAR_TTS".equals(intent.getAction())) {
                if (tts != null) {
                    try {
                        tts.stop();
                        tts.shutdown();
                    } catch (Exception e) {}
                }
                tts = new TextToSpeech(this, this);
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    private void enviarAPHP(final String titulo, final String texto) {
        new Thread(() -> {
            try {
                URL url = new URL("https://oscarcueva.alwaysdata.net/recibir_yape.php");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                String data = "titulo=" + java.net.URLEncoder.encode(titulo, "UTF-8") + "&texto=" + java.net.URLEncoder.encode(texto, "UTF-8");
                OutputStream os = conn.getOutputStream();
                os.write(data.getBytes());
                os.flush();
                os.close();
                int responseCode = conn.getResponseCode();
                Log.d(TAG, "PHP Response Code: " + responseCode);
                conn.disconnect();
            } catch (Exception e) {
                Log.e(TAG, "Error PHP: " + e.getMessage());
            }
        }).start();
    }
}