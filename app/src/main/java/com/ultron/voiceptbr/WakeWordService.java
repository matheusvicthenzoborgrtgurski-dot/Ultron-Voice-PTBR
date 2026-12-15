package com.ultron.voiceptbr;

import android.app.*;
import android.content.*;
import android.os.*;
import android.speech.*;
import java.text.Normalizer;
import java.util.*;

public class WakeWordService extends Service {
    public static final String ACTION_WAKE_DETECTED = "com.ultron.voiceptbr.WAKE_DETECTED";
    private static final String CHANNEL = "ultron_wake";
    private SpeechRecognizer recognizer;
    private final Handler handler = new Handler();
    private boolean stopped = false;

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    "Escuta do Ultron", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) {
            stopped = true;
            stopSelf();
            return START_NOT_STICKY;
        }
        stopped = false;
        startForeground(501, ongoingNotification());
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle b) {}
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float v) {}
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() {}
                public void onError(int e) { retry(); }
                public void onResults(Bundle b) {
                    ArrayList<String> words = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (isWakeWord(words)) detected(); else retry();
                }
                public void onPartialResults(Bundle b) {}
                public void onEvent(int e, Bundle b) {}
            });
        }
        listen();
        return START_STICKY;
    }

    private void listen() {
        if (stopped || recognizer == null) return;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try { recognizer.startListening(i); } catch (Exception e) { retry(); }
    }

    private void retry() {
        if (!stopped) {
            handler.removeCallbacksAndMessages(null);
            if (recognizer != null) {
                try { recognizer.cancel(); } catch (Exception ignored) {}
            }
            handler.postDelayed(this::listen, 1200);
        }
    }

    private boolean isWakeWord(ArrayList<String> values) {
        if (values == null) return false;
        for (String value : values) {
            String normalized = Normalizer.normalize(value.toLowerCase(Locale.ROOT),
                    Normalizer.Form.NFD).replaceAll("\\p{M}", "");
            for (String word : normalized.split("[^a-z]+")) {
                if (word.equals("ultron") || word.equals("ultrao") || word.equals("altron")) return true;
            }
        }
        return false;
    }

    private void detected() {
        if (stopped) return;
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("wake_detected", true);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 502, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = builder().setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Ultron detectado")
                .setContentText("Toque para fazer sua pergunta.")
                .setContentIntent(pi).setAutoCancel(true);
        getSystemService(NotificationManager.class).notify(502, b.build());
        // Libera o microfone antes de a MainActivity iniciar a escuta da pergunta.
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
        stopForeground(true);
        stopSelf();
        sendBroadcast(new Intent(ACTION_WAKE_DETECTED));
    }

    private Notification ongoingNotification() {
        Intent stop = new Intent(this, WakeWordService.class);
        stop.setAction("STOP");
        PendingIntent action = PendingIntent.getService(this, 501, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return builder().setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Ultron está ouvindo")
                .setContentText("Aguardando a palavra-chave. Tela apagada permitida.")
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Desativar", action).build();
    }

    private Notification.Builder builder() {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
    }

    @Override public void onDestroy() {
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception e) {}
            recognizer.destroy();
            recognizer = null;
        }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}