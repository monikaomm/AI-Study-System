package com.studyplan.common;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 导出用的 CSV（UC-T-13）：UTF-8 带 BOM，Excel 直接双击打开不乱码；逗号分隔、CRLF 换行，按 RFC 4180 加引号。
 * 防公式注入：文本单元格以 = + - @ 或制表 / 回车开头时前面加一个单引号，避免 Excel 把学生写的内容当公式执行；数字不处理。
 */
public final class Csv {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final StringBuilder out = new StringBuilder();
    private int rows;

    public Csv row(Object... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(cell(cells[i]));
        }
        out.append("\r\n");
        rows++;
        return this;
    }

    public Csv blank() {
        out.append("\r\n");
        return this;
    }

    public int rows() {
        return rows;
    }

    public byte[] toBytes() {
        byte[] body = out.toString().getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[body.length + 3];
        bytes[0] = (byte) 0xEF;
        bytes[1] = (byte) 0xBB;
        bytes[2] = (byte) 0xBF;
        System.arraycopy(body, 0, bytes, 3, body.length);
        return bytes;
    }

    static String cell(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Number n) {
            return n instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString() : n.toString();
        }
        String s = v instanceof LocalDateTime t ? t.format(TIME) : v instanceof LocalDate d ? d.toString() : v.toString();
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
            s = "'" + s;
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s = '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }
}
