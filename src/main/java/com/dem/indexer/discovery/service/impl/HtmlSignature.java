package com.dem.indexer.discovery.service.impl;

import java.util.List;

final class HtmlSignature {

    private static final List<String> HTML_SIGNATURES = List.of("<!doctype html", "<html");
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private HtmlSignature() {}

    static boolean startsLikeHtml(byte[] body) {
        int offset = firstContentOffset(body);
        return HTML_SIGNATURES.stream().anyMatch(signature -> startsWithIgnoreCase(body, offset, signature));
    }

    static int firstContentOffset(byte[] body) {
        int start = hasUtf8Bom(body) ? UTF8_BOM.length : 0;
        while (start < body.length && Character.isWhitespace(body[start] & 0xFF)) {
            start++;
        }
        return start;
    }

    private static boolean hasUtf8Bom(byte[] body) {
        return body.length >= UTF8_BOM.length
                && body[0] == UTF8_BOM[0]
                && body[1] == UTF8_BOM[1]
                && body[2] == UTF8_BOM[2];
    }

    private static boolean startsWithIgnoreCase(byte[] body, int offset, String signature) {
        if (body.length - offset < signature.length()) {
            return false;
        }
        for (int i = 0; i < signature.length(); i++) {
            if (Character.toLowerCase((char) (body[offset + i] & 0xFF)) != signature.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
