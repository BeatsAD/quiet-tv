package home.quiet.tv;

/** Lowercase wire representation shared by settings, backups and media. */
final class Hex {
    private static final String DIGITS = "0123456789abcdef";
    private Hex() {}

    static String encode(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 255;
            result[2 * i] = DIGITS.charAt(b >>> 4);
            result[2 * i + 1] = DIGITS.charAt(b & 15);
        }
        return new String(result);
    }
}
