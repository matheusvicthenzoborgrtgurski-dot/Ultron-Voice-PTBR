package com.ultron.voiceptbr;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

public class UltronAccessibilityService extends AccessibilityService {
    private static volatile UltronAccessibilityService instance;
    private static volatile String pendingQuestion;
    private static volatile int chatStage = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int sendAttempts = 0;
    private int responseAttempts = 0;

    private final Runnable sendRunnable = new Runnable() {
        @Override public void run() {
            if (chatStage != 2) return;
            AccessibilityNodeInfo root = getRootInActiveWindow();
            AccessibilityNodeInfo send = root == null ? null : findSendButton(root);
            if (send != null && send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                chatStage = 3;
                responseAttempts = 0;
                MainActivity.updateChatGPTStatus("Pergunta enviada ao ChatGPT. Aguardando a resposta...");
                // Inicia a leitura por polling; não depende de o ChatGPT emitir outro evento.
                handler.removeCallbacks(responseRunnable);
                handler.postDelayed(responseRunnable, 6000);
                return;
            }
            sendAttempts++;
            if (sendAttempts < 8) {
                handler.postDelayed(this, 900);
            } else {
                MainActivity.updateChatGPTStatus("Pergunta preenchida. Toque em Enviar no ChatGPT.");
                chatStage = 5;
            }
        }
    };

    private final Runnable responseRunnable = new Runnable() {
        @Override public void run() {
            if (chatStage != 3) return;
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) {
                retryResponseRead();
                return;
            }
            String visible = collectAllText(root);
            String answer = textAfterQuestion(visible, pendingQuestion);
            if (answer.length() < 2 || isOnlyChatGPTInterfaceText(answer)) {
                retryResponseRead();
                return;
            }
            chatStage = 4;
            MainActivity.deliverChatGPTAnswer(answer);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    public static boolean isEnabled() {
        return instance != null;
    }

    public static boolean startChatGPTQuestion(Context context, String question) {
        if (instance == null || question == null || question.trim().isEmpty()) return false;
        Intent launch = context.getPackageManager().getLaunchIntentForPackage("com.openai.chatgpt");
        if (launch == null) return false;
        pendingQuestion = question.trim();
        chatStage = 1;
        instance.sendAttempts = 0;
        instance.handler.removeCallbacks(instance.sendRunnable);
        instance.handler.removeCallbacks(instance.responseRunnable);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(launch);
            MainActivity.updateChatGPTStatus("Aguardando o campo de mensagem do ChatGPT...");
            return true;
        } catch (Exception e) {
            chatStage = 0;
            return false;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || chatStage == 0 || chatStage == 4 || chatStage == 5) return;
        int type = event.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && type != AccessibilityEvent.TYPE_VIEW_FOCUSED
                && type != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        if (chatStage == 1) {
            AccessibilityNodeInfo field = findEditable(root);
            if (field != null) {
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        pendingQuestion);
                if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    chatStage = 2;
                    sendAttempts = 0;
                    MainActivity.updateChatGPTStatus("Pergunta preenchida no ChatGPT...");
                    handler.removeCallbacks(sendRunnable);
                    handler.postDelayed(sendRunnable, 900);
                }
            }
        }
    }

    private void retryResponseRead() {
        responseAttempts++;
        if (responseAttempts >= 24) {
            chatStage = 5;
            MainActivity.updateChatGPTStatus(
                    "O ChatGPT abriu, mas não consegui capturar a resposta. Deixe a resposta visível e tente novamente.");
            return;
        }
        handler.postDelayed(responseRunnable, 2500);
    }

    private boolean isOnlyChatGPTInterfaceText(String answer) {
        String normalized = Normalizer.normalize(answer.toLowerCase(Locale.ROOT),
                Normalizer.Form.NFD).replaceAll("\\p{M}", "").trim();
        return normalized.isEmpty()
                || normalized.matches("(?:copiar|editar|compartilhar|boa resposta|ma resposta|pensando|pesquisando|\u00e1udio|ler em voz alta|regenerar).*");
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && node.isEnabled()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findEditable(node.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    private AccessibilityNodeInfo findSendButton(AccessibilityNodeInfo node) {
        if (node == null) return null;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        String viewId = node.getViewIdResourceName();
        String label = ((text == null ? "" : text.toString()) + " "
                + (desc == null ? "" : desc.toString()) + " "
                + (viewId == null ? "" : viewId)).toLowerCase(Locale.ROOT);
        if (label.contains("send") || label.contains("enviar")) {
            AccessibilityNodeInfo current = node;
            while (current != null) {
                if (current.isClickable() && current.isEnabled()) return current;
                current = current.getParent();
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findSendButton(node.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    private String collectAllText(AccessibilityNodeInfo root) {
        StringBuilder out = new StringBuilder();
        collectText(root, out);
        return out.toString().trim();
    }

    private static void collectText(AccessibilityNodeInfo node, StringBuilder out) {
        if (node == null || out.length() > 12000) return;

        // Não usa contentDescription: ele contém rótulos de ícones,
        // dicas de campos e nomes de botões, não a resposta do assistente.
        // Também ignora o texto próprio de campos editáveis e controles clicáveis.
        if (!node.isEditable() && !node.isClickable()) {
            CharSequence text = node.getText();
            if (text != null && text.length() > 0) {
                String value = text.toString().trim();
                if (!value.isEmpty() && !out.toString().contains(value)) {
                    if (out.length() > 0) out.append("\n");
                    out.append(value);
                }
            }
        }

        // Percorre os filhos mesmo quando o contêiner é clicável:
        // a resposta pode estar em TextViews dentro dele.
        for (int i = 0; i < node.getChildCount(); i++) {
            collectText(node.getChild(i), out);
        }
    }

    private String textAfterQuestion(String visible, String question) {
        if (visible == null || question == null || question.trim().isEmpty()) return "";
        String lowerVisible = visible.toLowerCase(new Locale("pt", "BR"));
        String lowerQuestion = question.toLowerCase(new Locale("pt", "BR")).trim();
        int at = lowerVisible.lastIndexOf(lowerQuestion);
        if (at < 0) return "";

        // A resposta vem depois da última ocorrência da pergunta na conversa.
        String tail = visible.substring(Math.min(visible.length(), at + question.length()));
        StringBuilder answer = new StringBuilder();
        String[] lines = tail.split("\\R");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String normalized = Normalizer.normalize(line.toLowerCase(Locale.ROOT),
                    Normalizer.Form.NFD).replaceAll("\\p{M}", "").trim();

            // Descarta controles e rótulos da interface, sem remover palavras do conteúdo.
            if (normalized.matches("^(copiar|editar|compartilhar|boa resposta|ma resposta|"
                    + "ler em voz alta|regenerar|pesquisar na web|fontes|resposta copiada)$")) continue;
            if (normalized.startsWith("voce:") || normalized.startsWith("ultron:")) continue;
            line = line.replaceAll("(?i)\\b(copiar|editar mensagem|compartilhar|ler em voz alta)\\b", "").trim();
            if (line.isEmpty()) continue;
            if (answer.length() > 0) answer.append("\n");
            answer.append(line);
        }
        String result = answer.toString().trim();
        if (result.length() > 5000) result = result.substring(0, 5000);
        return result;
    }

    public static boolean clickVisibleText(String text) {
        UltronAccessibilityService service = instance;
        if (service == null || text == null || text.trim().isEmpty()) return false;
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return false;
        List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByText(text.trim());
        if (matches == null) return false;
        for (AccessibilityNodeInfo node : matches) {
            AccessibilityNodeInfo current = node;
            while (current != null) {
                if (current.isClickable() && current.isEnabled()) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
                current = current.getParent();
            }
        }
        return false;
    }

    public static boolean typeIntoFocusedField(String text) {
        UltronAccessibilityService service = instance;
        if (service == null || text == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || !focused.isEditable()) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    public static String readVisibleText() {
        UltronAccessibilityService service = instance;
        if (service == null) return null;
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return null;
        StringBuilder result = new StringBuilder();
        collectText(root, result);
        String value = result.toString().trim();
        if (value.length() > 3500) value = value.substring(0, 3500);
        return value;
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(sendRunnable);
        handler.removeCallbacks(responseRunnable);
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
