package com.ultron.voiceptbr;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.os.Bundle;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class UltronAccessibilityService extends AccessibilityService {
    private static volatile UltronAccessibilityService instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    public static boolean isEnabled() {
        return instance != null;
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

    private static void collectText(AccessibilityNodeInfo node, StringBuilder out) {
        if (node == null || out.length() >= 3500) return;
        CharSequence text = node.getText();
        if (text == null || text.length() == 0) text = node.getContentDescription();
        if (text != null && text.length() > 0) {
            String value = text.toString().trim();
            if (!value.isEmpty() && !out.toString().contains(value)) {
                if (out.length() > 0) out.append(". ");
                out.append(value);
            }
        }
        for (int i = 0; i < node.getChildCount() && out.length() < 3500; i++) {
            collectText(node.getChild(i), out);
        }
    }
}
