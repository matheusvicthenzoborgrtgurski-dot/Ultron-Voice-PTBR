package com.ultron.voiceptbr;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.BatteryManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.speech.tts.TextToSpeech;
import android.media.AudioManager;
import android.content.IntentFilter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import java.util.ArrayList;
import java.text.Normalizer;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQUEST_AUDIO = 41;
    private SpeechRecognizer recognizer;
    private TextView status;
    private TextView transcript;
    private Button listenButton;
    private BroadcastReceiver wakeReceiver;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private static volatile MainActivity activeInstance;
    private static final String ULTRON_API = "http://127.0.0.1:8000/v1/ultron/reply";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildScreen();
        wakeReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (WakeWordService.ACTION_WAKE_DETECTED.equals(intent.getAction())) {
                    status.setText("Ultron detectado. Faça sua pergunta...");
                    beginListening();
                }
            }
        };
        registerReceiver(wakeReceiver, new android.content.IntentFilter(WakeWordService.ACTION_WAKE_DETECTED));
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                int languageResult = tts.setLanguage(new Locale("pt", "BR"));
                ttsReady = languageResult != TextToSpeech.LANG_MISSING_DATA
                        && languageResult != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.setText("Reconhecimento de voz indisponível neste aparelho.");
            listenButton.setEnabled(false);
            return;
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                status.setText("Pode falar em português...");
            }
            @Override public void onBeginningOfSpeech() {
                status.setText("Ouvindo...");
            }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() {
                status.setText("Processando voz...");
            }
            @Override public void onError(int error) {
                status.setText(errorMessage(error));
                listenButton.setEnabled(true);
            }
            @Override public void onResults(Bundle results) {
                showResults(results);
            }
            @Override public void onPartialResults(Bundle partialResults) {
                ArrayList<String> values = partialResults.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION);
                if (values != null && !values.isEmpty()) {
                    transcript.setText(values.get(0));
                }
            }
            @Override public void onEvent(int eventType, Bundle params) { }
        });
        if (getIntent() != null && getIntent().getBooleanExtra("wake_detected", false)) {
            getIntent().removeExtra("wake_detected");
            beginListening();
        }
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 28, 24, 24);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF101522);

        TextView title = new TextView(this);
        title.setText("ULTRON VOICE");
        title.setTextColor(0xFF72E6D1);
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Reconhecimento de voz • Português brasileiro");
        subtitle.setTextColor(0xFFCFD8E8);
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
        subParams.topMargin = 10;
        root.addView(subtitle, subParams);

        status = new TextView(this);
        status.setText("Pronto para ouvir.");
        status.setTextColor(0xFF72E6D1);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = 30;
        root.addView(status, statusParams);

        listenButton = new Button(this);
        listenButton.setText("FALAR COM ULTRON");
        LinearLayout.LayoutParams listenParams = new LinearLayout.LayoutParams(-1, -2);
        listenParams.topMargin = 20;
        root.addView(listenButton, listenParams);
        listenButton.setOnClickListener(v -> beginListening());

        Button backgroundButton = new Button(this);
        backgroundButton.setText("ATIVAR ESCUTA COM TELA APAGADA");
        LinearLayout.LayoutParams backgroundParams = new LinearLayout.LayoutParams(-1, -2);
        backgroundParams.topMargin = 8;
        root.addView(backgroundButton, backgroundParams);
        backgroundButton.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 42);
                return;
            }
            startService(new Intent(this, WakeWordService.class));
            status.setText("Escuta em segundo plano ativada. Diga: Ultron.");
        });

        Button modelButton = new Button(this);
        modelButton.setText("BAIXAR MODELO OFFLINE");
        LinearLayout.LayoutParams modelParams = new LinearLayout.LayoutParams(-1, -2);
        modelParams.topMargin = 8;
        root.addView(modelButton, modelParams);
        modelButton.setOnClickListener(v -> {
            modelButton.setEnabled(false);
            status.setText("Baixando e preparando o reconhecimento offline...");
            VoskModelInstaller.install(this, new VoskModelInstaller.Callback() {
                @Override public void onComplete(java.io.File modelDirectory) {
                    status.setText("Modelo offline instalado. Próxima etapa: testar a palavra Ultron.");
                    modelButton.setText("MODELO OFFLINE INSTALADO");
                    modelButton.setEnabled(true);
                }
                @Override public void onError(Exception error) {
                    status.setText("Falha ao instalar o modelo: " + error.getMessage());
                    modelButton.setEnabled(true);
                }
            });
        });

        Button testWakeButton = new Button(this);
        testWakeButton.setText("TESTAR PALAVRA ULTRON (7 SEGUNDOS)");
        LinearLayout.LayoutParams testParams = new LinearLayout.LayoutParams(-1, -2);
        testParams.topMargin = 8;
        root.addView(testWakeButton, testParams);
        testWakeButton.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
                status.setText("Permita o microfone e toque em testar novamente.");
                return;
            }
            java.io.File modelDir = VoskModelInstaller.getModelDirectory(this);
            if (!new java.io.File(modelDir, "final.mdl").isFile()
                    && !new java.io.File(modelDir, "am/final.mdl").isFile()) {
                status.setText("Instale primeiro o modelo offline.");
                return;
            }
            testWakeButton.setEnabled(false);
            listenButton.setEnabled(false);
            transcript.setText("Teste offline iniciado. Diga: Ultron");
            VoskWakeWordTester.test(this, new VoskWakeWordTester.Callback() {
                @Override public void onStatus(String message) {
                    status.setText(message);
                }
                @Override public void onFinished(boolean detected, String recognizedText) {
                    status.setText(detected ? "Palavra ULTRON detectada!" :
                            "Teste concluído. Não detectei Ultron.");
                    transcript.setText("Reconhecimento offline: " +
                            (recognizedText.isEmpty() ? "(nenhuma fala reconhecida)" : recognizedText));
                    testWakeButton.setEnabled(true);
                    listenButton.setEnabled(true);
                }
                @Override public void onError(Exception error) {
                    status.setText("Erro no teste offline: " + error.getMessage());
                    testWakeButton.setEnabled(true);
                    listenButton.setEnabled(true);
                }
            });
        });

        ScrollView scroll = new ScrollView(this);
        transcript = new TextView(this);
        transcript.setText("Sua transcrição aparecerá aqui.");
        transcript.setTextColor(0xFFFFFFFF);
        transcript.setTextSize(18);
        transcript.setPadding(16, 16, 16, 16);
        transcript.setBackgroundColor(0xFF202A3A);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1);
        scrollParams.topMargin = 24;
        root.addView(scroll, scrollParams);
        scroll.addView(transcript);

        Button copyButton = new Button(this);
        copyButton.setText("COPIAR TRANSCRIÇÃO");
        root.addView(copyButton, new LinearLayout.LayoutParams(-1, -2));
        copyButton.setOnClickListener(v -> copyTranscript());

        setContentView(root);
    }

    private void beginListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
            return;
        }
        if (recognizer == null) return;
        transcript.setText("");
        listenButton.setEnabled(false);
        status.setText("Preparando microfone...");
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR");
        intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            status.setText("Não foi possível iniciar o reconhecimento.");
            listenButton.setEnabled(true);
        }
    }

    private void showResults(Bundle results) {
        ArrayList<String> values = results.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        if (values != null && !values.isEmpty()) {
            transcript.setText(values.get(0));
            status.setText("Voz reconhecida em português.");
            handleVoiceCommand(values.get(0));
        } else {
            status.setText("Não consegui entender. Tente novamente.");
        }
        listenButton.setEnabled(true);
    }


    private void handleVoiceCommand(String spokenText) {
        String chatQuestion = extractChatGPTQuestion(spokenText);
        if (chatQuestion != null) {
            if (!UltronAccessibilityService.isEnabled()) {
                answerLocally("Ative a Acessibilidade do Ultron Voice nas configurações do Android.");
            } else {
                status.setText("Abrindo o ChatGPT para enviar sua pergunta...");
                boolean started = UltronAccessibilityService.startChatGPTQuestion(this, chatQuestion);
                if (!started) answerLocally("Não consegui abrir o aplicativo oficial do ChatGPT.");
            }
            return;
        }

        String normalized = Normalizer.normalize(
                spokenText.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");

        boolean asksToOpen = normalized.contains("abra")
                || normalized.contains("abrir")
                || normalized.contains("abre")
                || normalized.contains("inicie")
                || normalized.contains("iniciar")
                || normalized.contains("executar")
                || normalized.contains("execute");

        if (asksToOpen && normalized.contains("navegador")) {
            try {
                Intent browserIntent = new Intent(
                        Intent.ACTION_VIEW, Uri.parse("https://www.google.com"));
                startActivity(browserIntent);
                status.setText("Abrindo o navegador...");
            } catch (Exception e) {
                status.setText("Não encontrei um navegador disponível.");
                Toast.makeText(this, "Instale ou habilite um navegador.",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }

        if (asksToOpen && openAllowedApp(normalized)) {
            return;
        }

        if (asksToOpen && openAnyInstalledApp(normalized)) {
            return;
        }

        if (handleAccessibilityCommand(spokenText, normalized)) {
            return;
        }

        if (handleDeviceCommand(normalized)) {
            return;
        }

        sendToUltron(spokenText);
    }

    // Abre qualquer aplicativo que tenha um ícone de inicialização no aparelho.
    private boolean openAnyInstalledApp(String command) {
        android.content.pm.PackageManager pm = getPackageManager();
        Intent launcherQuery = new Intent(Intent.ACTION_MAIN);
        launcherQuery.addCategory(Intent.CATEGORY_LAUNCHER);
        for (android.content.pm.ResolveInfo info : pm.queryIntentActivities(launcherQuery, 0)) {
            String packageName = info.activityInfo.packageName;
            Intent launch = pm.getLaunchIntentForPackage(packageName);
            if (launch == null) continue;
            CharSequence labelValue = info.loadLabel(pm);
            String label = Normalizer.normalize(labelValue.toString().toLowerCase(Locale.ROOT),
                    Normalizer.Form.NFD).replaceAll("\\p{M}", "");
            if (!label.isEmpty() && command.replace(" ", "").contains(label.replace(" ", ""))) {
                try {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    status.setText("Abrindo " + labelValue + "...");
                } catch (Exception e) {
                    status.setText("Não foi possível abrir " + labelValue + ".");
                }
                return true;
            }
        }
        return false;
    }

    // Interações na tela só são executadas após o usuário habilitar o serviço nas configurações.
    private boolean handleAccessibilityCommand(String spokenText, String normalized) {
        if (normalized.contains("leia a tela") || normalized.contains("ler a tela")
                || normalized.contains("o que aparece na tela")) {
            String content = UltronAccessibilityService.readVisibleText();
            if (content == null || content.trim().isEmpty()) {
                answerLocally("Não consegui ler o conteúdo desta tela. Confira se a Acessibilidade do Ultron está ativada.");
            } else {
                answerLocally("Na tela aparece: " + content);
            }
            return true;
        }
        String lower = spokenText.toLowerCase(new Locale("pt", "BR"));
        int clickAt = lower.indexOf("toque em ");
        if (clickAt < 0) clickAt = lower.indexOf("clique em ");
        if (clickAt >= 0) {
            int start = lower.indexOf(" em ", clickAt) + 4;
            String target = spokenText.substring(Math.min(start, spokenText.length())).trim();
            boolean clicked = UltronAccessibilityService.clickVisibleText(target);
            answerLocally(clicked ? "Toquei em " + target + "." :
                    "Não encontrei " + target + " na tela. Verifique se a Acessibilidade está ativada.");
            return true;
        }
        int typeAt = lower.indexOf("digite ");
        if (typeAt < 0) typeAt = lower.indexOf("escreva ");
        if (typeAt >= 0) {
            int start = lower.indexOf(' ', typeAt) + 1;
            String value = spokenText.substring(Math.min(start, spokenText.length())).trim();
            boolean typed = UltronAccessibilityService.typeIntoFocusedField(value);
            answerLocally(typed ? "Texto digitado no campo selecionado." :
                    "Não encontrei um campo de texto selecionado ou a Acessibilidade não está ativada.");
            return true;
        }
        return false;
    }

    // Consultas e ajustes locais simples; não dependem da internet.
    private boolean handleDeviceCommand(String command) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);

        if (command.contains("bateria")) {
            Intent battery = registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) {
                answerLocally("Não consegui consultar a bateria.");
                return true;
            }
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) {
                int percent = Math.round(level * 100f / scale);
                answerLocally("A bateria está em " + percent + " por cento.");
            } else {
                answerLocally("Não consegui ler o nível da bateria.");
            }
            return true;
        }

        if (command.contains("volume")) {
            if (audio == null) {
                answerLocally("O controle de volume não está disponível.");
                return true;
            }
            if (command.contains("aument") || command.contains("mais alto")
                    || command.contains("subir")) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                answerLocally("Aumentei um nível do volume de mídia.");
            } else if (command.contains("diminu") || command.contains("abaix")
                    || command.contains("mais baixo") || command.contains("reduz")) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                answerLocally("Diminui um nível do volume de mídia.");
            } else {
                int current = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                int maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                answerLocally("O volume de mídia está em " + current
                        + " de " + maximum + ".");
            }
            return true;
        }
        return false;
    }

    private void answerLocally(String answer) {
        transcript.setText("Ultron: " + answer);
        status.setText("Comando executado no celular.");
        listenButton.setEnabled(true);
        if (ttsReady && tts != null) {
            tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "ultron-local");
        }
    }

    // Somente aplicativos explicitamente permitidos podem ser iniciados por voz.
    private boolean openAllowedApp(String command) {
        String packageName = null;
        String appName = null;
        Intent directIntent = null;

        if (command.contains("whatsapp") || command.contains("whats app")) {
            packageName = "com.whatsapp";
            appName = "WhatsApp";
        } else if (command.contains("youtube")) {
            packageName = "com.google.android.youtube";
            appName = "YouTube";
        } else if (command.contains("google maps") || command.contains("google mapas")
                || command.contains("mapas")) {
            packageName = "com.google.android.apps.maps";
            appName = "Google Maps";
        } else if (command.contains("camera") || command.contains("câmera")) {
            directIntent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            appName = "Câmera";
        } else if (command.contains("configuracoes") || command.contains("configuracao")
                || command.contains("configurações") || command.contains("configuração")
                || command.contains("ajustes")) {
            directIntent = new Intent(android.provider.Settings.ACTION_SETTINGS);
            appName = "Configurações";
        } else if (command.contains("telefone") || command.contains("discador")) {
            directIntent = new Intent(Intent.ACTION_DIAL);
            appName = "Telefone";
        } else if (command.contains("acessibilidade")) {
            directIntent = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS);
            appName = "Configurações de Acessibilidade";
        }

        if (packageName == null && directIntent == null) return false;

        try {
            Intent launch = directIntent;
            if (packageName != null) {
                launch = getPackageManager().getLaunchIntentForPackage(packageName);
            }
            if (launch == null) {
                status.setText(appName + " não está instalado ou disponível.");
                Toast.makeText(this, appName + " não encontrado.", Toast.LENGTH_LONG).show();
                return true;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            status.setText("Abrindo " + appName + "...");
        } catch (Exception e) {
            status.setText("Não foi possível abrir " + appName + ".");
        }
        return true;
    }

private String extractChatGPTQuestion(String spokenText) {
        if (spokenText == null) return null;
        String original = spokenText.trim();
        String normalized = Normalizer.normalize(
                original.toLowerCase(new Locale("pt", "BR")), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").trim();

        // Forma natural: "Ultron, qual é a capital da França?"
        if (normalized.matches("^ultron(?:[,;:]?\\s+).+")) {
            String question = original.replaceFirst("(?i)^\\s*ultron\\s*[,;:]?\\s*", "").trim();
            return question.isEmpty() ? null : question;
        }

        // Mantém compatibilidade com o comando explícito antigo.
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "chat\\s*(?:gpt|de\\s*pt)", java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher matcher = pattern.matcher(original);
        if (!matcher.find()) return null;
        String before = normalized.substring(0, Math.min(normalized.length(), matcher.start()));
        if (!(before.contains("pergunte") || before.contains("perguntar")
                || before.contains("pergunta") || before.contains("consulte"))) return null;
        int start = matcher.end();
        while (start < original.length()
                && (original.charAt(start) == ':' || original.charAt(start) == ','
                || Character.isWhitespace(original.charAt(start)))) start++;
        String question = original.substring(start).trim();
        return question.isEmpty() ? null : question;
    }

public static void deliverChatGPTAnswer(String answer) {
        MainActivity activity = activeInstance;
        if (activity == null || answer == null || answer.trim().isEmpty()) return;
        activity.runOnUiThread(() -> {
            activity.transcript.setText("ChatGPT: " + answer);
            activity.status.setText("Resposta do ChatGPT recebida.");
            activity.listenButton.setEnabled(true);
            if (activity.ttsReady && activity.tts != null) {
                activity.tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "ultron-chatgpt-reply");
            }
        });
    }

public static void updateChatGPTStatus(String message) {
        MainActivity activity = activeInstance;
        if (activity == null || message == null) return;
        activity.runOnUiThread(() -> activity.status.setText(message));
    }

    private void sendToUltron(String spokenText) {
        status.setText("Enviando para o Ultron...");
        listenButton.setEnabled(false);

        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                JSONObject message = new JSONObject();
                message.put("role", "user");
                message.put("content", spokenText);

                JSONArray messages = new JSONArray();
                messages.put(message);

                JSONObject payload = new JSONObject();
                payload.put("conversation_id", "voice");
                payload.put("messages", messages);

                connection = (HttpURLConnection) new URL(ULTRON_API).openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(90000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");

                byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }

                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                StringBuilder response = new StringBuilder();
                if (stream != null) {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            response.append(line);
                        }
                    }
                }
                if (code < 200 || code >= 300) {
                    throw new Exception("Servidor respondeu HTTP " + code);
                }

                JSONObject json = new JSONObject(response.toString());
                String answer = json.optString("text", "").trim();
                if (answer.isEmpty()) answer = "Recebi sua mensagem, mas não veio texto na resposta.";

                final String finalAnswer = answer;
                runOnUiThread(() -> {
                    transcript.setText("Você: " + spokenText + "\n\nUltron: " + finalAnswer);
                    status.setText("Ultron respondeu.");
                    listenButton.setEnabled(true);
                    if (ttsReady && tts != null) {
                        tts.speak(finalAnswer, TextToSpeech.QUEUE_FLUSH, null, "ultron-reply");
                    }
                });
            } catch (Exception e) {
                final String error = e.getMessage() == null
                        ? "Falha ao conectar ao servidor." : e.getMessage();
                runOnUiThread(() -> {
                    status.setText("Não consegui falar com o servidor Ultron.");
                    transcript.setText("Você: " + spokenText
                            + "\n\nErro: " + error
                            + "\n\nConfira se o servidor está ativo no Termux.");
                    listenButton.setEnabled(true);
                });
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    private void copyTranscript() {
        String value = transcript.getText().toString();
        if (value.isEmpty() || value.equals("Sua transcrição aparecerá aqui.")) {
            Toast.makeText(this, "Ainda não há transcrição.", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("Ultron transcript", value));
        Toast.makeText(this, "Transcrição copiada.", Toast.LENGTH_SHORT).show();
    }

    private String errorMessage(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO: return "Erro ao capturar áudio.";
            case SpeechRecognizer.ERROR_CLIENT: return "Erro no serviço de voz.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Permissão do microfone necessária.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "Verifique a conexão com a internet.";
            case SpeechRecognizer.ERROR_NO_MATCH: return "Não entendi. Tente falar novamente.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "Reconhecimento ocupado. Tente novamente.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "Não detectei fala.";
            default: return "Falha no reconhecimento. Tente novamente.";
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if ((requestCode == REQUEST_AUDIO || requestCode == 42) && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (requestCode == 42) {
                startService(new Intent(this, WakeWordService.class));
                status.setText("Escuta em segundo plano ativada. Diga: Ultron.");
            } else {
                beginListening();
            }
        } else if (requestCode == REQUEST_AUDIO || requestCode == 42) {
            status.setText("Permissão do microfone não concedida.");
            listenButton.setEnabled(true);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("wake_detected", false)) {
            intent.removeExtra("wake_detected");
            beginListening();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
    }

    @Override
    protected void onDestroy() {
        if (wakeReceiver != null) {
            try { unregisterReceiver(wakeReceiver); } catch (Exception ignored) { }
            wakeReceiver = null;
        }
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        super.onDestroy();
    }
}
