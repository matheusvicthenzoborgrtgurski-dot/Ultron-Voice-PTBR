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

import java.io.IOException;

/** Runs a short, user-started offline diagnostic for the wake word. */
public final class VoskWakeWordTester {
    public interface Callback {
        void onStatus(String message);
        void onFinished(boolean detected, String recognizedText);
        void onError(Exception error);
    }

    private static final int SAMPLE_RATE = 16000;
    private static final int TEST_DURATION_MS = 9000;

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
                int bufferSize = Math.max(minBuffer * 2, 8192);
                recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, bufferSize);
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    throw new IOException("Microfone indisponível. Feche outros apps que estejam gravando áudio.");
                }

                byte[] buffer = new byte[4096];
                String lastNonEmptyText = "";
                boolean detected = false;
                main.post(() -> callback.onStatus("Ouvindo por 9 segundos... diga Ultron perto do microfone."));
                recorder.startRecording();
                long deadline = System.currentTimeMillis() + TEST_DURATION_MS;
                while (System.currentTimeMillis() < deadline && !detected) {
                    int read = recorder.read(buffer, 0, buffer.length);
                    if (read == AudioRecord.ERROR_INVALID_OPERATION
                            || read == AudioRecord.ERROR_BAD_VALUE
                            || read == AudioRecord.ERROR_DEAD_OBJECT) {
                        throw new IOException("Falha ao ler o áudio do microfone (" + read + ").");
                    }
                    if (read > 0) {
                        String candidate;
                        if (recognizer.acceptWaveForm(buffer, read)) {
                            candidate = extractText(recognizer.getResult());
                        } else {
                            candidate = extractText(recognizer.getPartialResult());
                        }
                        if (!candidate.isEmpty()) lastNonEmptyText = candidate;
                        if (matchesWakeWord(candidate) || matchesWakeWord(lastNonEmptyText)) {
                            detected = true;
                        }
                    }
                }

                String finalText = extractText(recognizer.getFinalResult());
                if (!finalText.isEmpty()) lastNonEmptyText = finalText;
                if (matchesWakeWord(finalText) || matchesWakeWord(lastNonEmptyText)) {
                    detected = true;
                }

                final boolean found = detected;
                final String text = lastNonEmptyText;
                main.post(() -> callback.onFinished(found, text));
            } catch (Exception e) {
                main.post(() -> callback.onError(e));
            } finally {
                if (recorder != null) {
                    try {
                        if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                            recorder.stop();
                        }
                    } catch (Exception ignored) { }
                    recorder.release();
                }
            }
        }, "ultron-wakeword-test").start();
    }

    private static boolean matchesWakeWord(String text) {
        String normalized = text == null ? "" : text.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-záàâãéêíóôõúüç]", "");
        // Accept common Portuguese speech-recognition renderings of the name.
        return normalized.contains("ultron")
                || normalized.contains("ultrao")
                || normalized.contains("altron");
    }

    private static String extractText(String json) {
        try {
            return new JSONObject(json).optString("text", "").trim();
        } catch (Exception ignored) {
            return "";
        }
    }
}
