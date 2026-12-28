package com.adrdevp.ledgerflow.admin;

/**
 * RFC 4180 CSV cell escaping with formula-injection neutralization
 * (prefixes cells starting with {@code =}, {@code +}, {@code -}, {@code @}, tab, or CR with a single quote).
 */
public final class CsvSanitizer {

    private CsvSanitizer() {
    }

    public static String escape(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String sanitized = raw.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        char first = sanitized.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t') {
            sanitized = "'" + sanitized;
        }
        boolean needsQuoting = sanitized.contains(",") || sanitized.contains("\"") || sanitized.startsWith("'");
        if (!needsQuoting) {
            return sanitized;
        }
        return "\"" + sanitized.replace("\"", "\"\"") + "\"";
    }
}
