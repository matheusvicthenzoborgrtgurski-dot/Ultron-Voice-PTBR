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

    private final Runnable sendRunnable = new Runnable() {
        @Override public void run() {
            if (chatStage != 2) return;
            AccessibilityNodeInfo root = getRootInActiveWindow();
            AccessibilityNodeInfo send = root == null ? null : findSendButton(root);
            if (send != null && send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                chatStage = 3;
                MainActivity.updateChatGPTStatus("Pergunta enviada ao ChatGPT. Aguardando a resposta...");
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
                handler.postDelayed(this, 2500);
                return;
            }
            String visible = collectAllText(root);
            String answer = textAfterQuestion(visible, pendingQuestion);
            if (answer.length() < 2) {
                handler.postDelayed(this, 3500);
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
        } else if (chatStage == 3 && type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // Aguarda a tela estabilizar antes de ler a resposta visível.
            handler.removeCallbacks(responseRunnable);
            handler.postDelayed(responseRunnable, 9000);
        }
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

    private void collectText(AccessibilityNodeInfo node, StringBuilder out) {
        if (node == null || out.length() > 12000) return;
        CharSequence text = node.getText();
        if (text == null || text.length() == 0) text = node.getContentDescription();
        if (text != null && text.length() > 0) {
            String value = text.toString().trim();
            if (!value.isEmpty() && !out.toString().contains(value)) {
                if (out.length() > 0) out.append("\n");
                out.append(value);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) collectText(node.getChild(i), out);
    }

    private String textAfterQuestion(String visible, String question) {
        if (visible == null || question == null) return "";
        String lowerVisible = visible.toLowerCase(new Locale("pt", "BR"));
        String lowerQuestion = question.toLowerCase(new Locale("pt", "BR")).trim();
        int at = lowerVisible.lastIndexOf(lowerQuestion);
        if (at < 0) return "";
        String answer = visible.substring(Math.min(visible.length(), at + question.length())).trim();
        answer = answer.replaceAll("(?i)(copiar|boa resposta|editar mensagem|compartilhar|\u00e1udio|ler em voz alta)", " ");
        answer = answer.replaceAll("\\s+", " ").trim();
        if (answer.length() > 5000) answer = answer.substring(0, 5000);
        return answer;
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
