package com.reasoncode.rag.ingestion.scrub;

/** Luhn (mod 10) checksum, used to tell card numbers from other digit runs. */
public final class LuhnCheck {

    private static final int MIN_LENGTH = 13;
    private static final int MAX_LENGTH = 19;

    private LuhnCheck() {
    }

    public static boolean isValid(String digits) {
        if (digits == null || digits.length() < MIN_LENGTH || digits.length() > MAX_LENGTH) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            char c = digits.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
            int d = c - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}
