package com.ultron.voiceptbr;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.IOException;

/** Runs a short, user-started offline test for the wake word. */
public final class VoskWakeWordTester {
    public interface Callback {
        void onStatus(String message);
        void onFinished(boolean detected, String recognizedText);
        void onError(Exception error);
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int TEST_DURATION_MS = 7000;

    private VoskWakeWordTester() { }

    public static void test(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            AudioRecord recorder = null;
            try (Model model = new Model(VoskModelInstaller.getModelDirectory(app).getAbsolutePath());
                 Recognizer recognizer = new Recognizer(model, (float) SAMPLE_RATE)) {

                int minBuffer = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                if (minBuffer <= 0) throw new IOException("Não consegui preparar o microfone.");
                int bufferSize = Math.max(minBuffer, 4096);
                recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, bufferSize);
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    throw new IOException("Microfone indisponível. Feche outros apps que estejam gravando áudio.");
                }

                byte[] buffer = new byte[bufferSize];
                String lastText = "";
                boolean detected = false;
                main.post(() -> callback.onStatus("Ouvindo por 7 segundos... diga: Ultron"));
                recorder.startRecording();
                long deadline = System.currentTimeMillis() + TEST_DURATION_MS;
                while (System.currentTimeMillis() < deadline && !detected) {
                    int read = recorder.read(buffer, 0, buffer.length);
                    if (read > 0) {
                        if (recognizer.acceptWaveForm(buffer, read)) {
                            lastText = extractText(recognizer.getResult());
                        } else {
                            lastText = extractText(recognizer.getPartialResult());
                        }
                        String normalized = lastText.toLowerCase(java.util.Locale.ROOT)
                                .replaceAll("[^a-záàâãéêíóôõúüç]", "");
                        if (normalized.contains("ultron")) detected = true;
                    }
                }
                if (!detected) {
                    String finalText = extractText(recognizer.getFinalResult());
                    if (!finalText.isEmpty()) lastText = finalText;
                    String normalized = lastText.toLowerCase(java.util.Locale.ROOT)
                            .replaceAll("[^a-záàâãéêíóôõúüç]", "");
                    detected = normalized.contains("ultron");
                }
                final boolean found = detected;
                final String text = lastText;
                main.post(() -> callback.onFinished(found, text));
            } catch (Exception e) {
                main.post(() -> callback.onError(e));
            } finally {
                if (recorder != null) {
                    try { recorder.stop(); } catch (Exception ignored) { }
                    recorder.release();
                }
            }
        }, "ultron-wakeword-test").start();
    }

    private static String extractText(String json) {
        try {
            return new JSONObject(json).optString("text", "").trim();
        } catch (Exception ignored) {
            return "";
        }
    }
}
