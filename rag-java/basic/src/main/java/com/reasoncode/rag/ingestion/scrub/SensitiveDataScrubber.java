package com.reasoncode.rag.ingestion.scrub;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

// =====================================================================
// STAGE 2 of 5: SCRUB (adapter)
// Order matters: card numbers first, then CVV and account numbers that sit
// next to a keyword, then email and phone. Cardholder names are not detected
// by pattern; see the limitations in README.md.
// =====================================================================
@Component
public class SensitiveDataScrubber implements Scrubber {

    public static final String PAN_REDACTED = "[PAN_REDACTED]";
    public static final String CVV_REDACTED = "[CVV_REDACTED]";
    public static final String ACCOUNT_REDACTED = "[ACCOUNT_REDACTED]";
    public static final String EMAIL_REDACTED = "[EMAIL_REDACTED]";
    public static final String PHONE_REDACTED = "[PHONE_REDACTED]";

    // 13 to 19 digits, optionally separated by single spaces or dashes.
    private static final Pattern CARD_RUN = Pattern.compile("(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)");
    // CVV/CVC only when a card keyword is close by, e.g. "CVV 123" or "cvc: 4567".
    private static final Pattern CVV = Pattern.compile(
            "(?i)(\\b(?:cvv2?|cvc2?|cid|security\\s+code)\\b[^\\d\\n]{0,15})\\d{3,4}(?!\\d)");
    // Account numbers only when labelled, e.g. "account number 12345678".
    private static final Pattern ACCOUNT = Pattern.compile(
            "(?i)(\\b(?:account|acct)(?:\\s+(?:no|number|num))?\\b[^\\d\\n]{0,15})\\d{6,17}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)(?:\\+?\\d{1,3}[ .-]?)?(?:\\(\\d{3}\\)|\\d{3})[ .-]?\\d{3}[ .-]?\\d{4}(?!\\d)");

    @Override
    public String scrub(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String s = redactCardNumbers(text);
        s = CVV.matcher(s).replaceAll("$1" + CVV_REDACTED);
        s = ACCOUNT.matcher(s).replaceAll("$1" + ACCOUNT_REDACTED);
        s = EMAIL.matcher(s).replaceAll(EMAIL_REDACTED);
        s = PHONE.matcher(s).replaceAll(PHONE_REDACTED);
        return s;
    }

    static String redactCardNumbers(String text) {
        Matcher m = CARD_RUN.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        int last = 0;
        while (m.find()) {
            String digits = m.group().replaceAll("\\D", "");
            out.append(text, last, m.start());
            out.append(LuhnCheck.isValid(digits) ? PAN_REDACTED : m.group());
            last = m.end();
        }
        out.append(text, last, text.length());
        return out.toString();
    }
}
