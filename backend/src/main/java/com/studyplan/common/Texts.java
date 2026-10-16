package com.studyplan.common;

import java.text.Normalizer;
import java.util.Locale;

public final class Texts {

    private Texts() {
    }

    public static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** 判断"同一题干"用：全角转半角、去掉所有空白、英文小写 */
    public static String normalizeStem(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    public static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
