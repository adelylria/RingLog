package com.adelylria.ringlog.importexport;

/** Lossless SpreadsheetML text encoding for streamed workbooks. */
public final class SpreadsheetXmlText {
    private SpreadsheetXmlText() { }

    /** Protect literal SpreadsheetML escapes and XML-invalid UTF-16 before serializing spreadsheet text. */
    public static String encode(String value) {
        StringBuilder escaped = null;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            boolean literalEscape = character == '_' && index + 6 < value.length()
                    && value.charAt(index + 1) == 'x' && value.charAt(index + 6) == '_'
                    && hex(value.charAt(index + 2)) && hex(value.charAt(index + 3))
                    && hex(value.charAt(index + 4)) && hex(value.charAt(index + 5));
            boolean unpaired = Character.isHighSurrogate(character)
                    ? index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))
                    : Character.isLowSurrogate(character)
                            && (index == 0 || !Character.isHighSurrogate(value.charAt(index - 1)));
            boolean invalidXml = character < 0x20 && character != '\t' && character != '\n' && character != '\r'
                    || character == 0xfffe || character == 0xffff || unpaired;
            if ((literalEscape || invalidXml) && escaped == null) {
                escaped = new StringBuilder(value.length() + 16).append(value, 0, index);
            }
            if (escaped != null) {
                if (literalEscape || invalidXml) {
                    escaped.append("_x");
                    for (int shift = 12; shift >= 0; shift -= 4) {
                        escaped.append("0123456789ABCDEF".charAt((character >>> shift) & 0xf));
                    }
                    escaped.append('_');
                } else {
                    escaped.append(character);
                }
            }
        }
        return escaped == null ? value : escaped.toString();
    }

    private static boolean hex(char character) {
        return character >= '0' && character <= '9' || character >= 'a' && character <= 'f'
                || character >= 'A' && character <= 'F';
    }

}
