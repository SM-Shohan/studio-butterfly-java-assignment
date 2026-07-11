package one.formwork.channel.sms.utils;

public class SegmentCalculator {
    private static final String GSM7_BASIC =
            "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞ\u001bÆæßÉ" +
                    " !\"#¤%&'()*+,-./0123456789:;<=>?" +
                    "¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§" +
                    "¿abcdefghijklmnopqrstuvwxyzäöñüà";

    private static final String GSM7_EXTENDED = "^{}\\[~]|€";

    static boolean isGsm7(String s) {
        for (char c : s.toCharArray()) {
            if (GSM7_BASIC.indexOf(c) < 0 && GSM7_EXTENDED.indexOf(c) < 0) return false;
        }
        return true;
    }

    static int weightedLength(String s) {
        int len = 0;
        for (char c : s.toCharArray()) {
            len += GSM7_EXTENDED.indexOf(c) >= 0 ? 2 : 1;
        }
        return len;
    }

    public static int calculateSegments(String body) {
        if (body == null || body.isEmpty()) return 1;
        boolean gsm7 = isGsm7(body);
        int len = gsm7 ? weightedLength(body) : body.length();
        int singleLimit = gsm7 ? 160 : 70;
        if (len <= singleLimit) return 1;
        int perSegment = gsm7 ? 153 : 67;
        return (int) Math.ceil((double) len / perSegment);
    }
}
