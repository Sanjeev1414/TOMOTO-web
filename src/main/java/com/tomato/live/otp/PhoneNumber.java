package com.tomato.live.otp;

import com.tomato.live.common.ApiException;

import java.util.regex.Pattern;

/** Indian mobile numbers only: 10 digits starting 6-9. Stored as +91XXXXXXXXXX. */
public final class PhoneNumber {

    private static final Pattern MOBILE = Pattern.compile("[6-9]\\d{9}");

    private PhoneNumber() {
    }

    /** Accepts "9876543210", "+91 98765 43210", "91-9876543210", "098765 43210". */
    public static String normalize(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("[\\s\\-()]", "");
        if (digits.startsWith("+91")) {
            digits = digits.substring(3);
        } else if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (!MOBILE.matcher(digits).matches()) {
            throw ApiException.badRequest("INVALID_PHONE", "Enter a valid 10-digit Indian mobile number");
        }
        return "+91" + digits;
    }

    /** +919876543210 -> +91******3210, for logs. */
    public static String mask(String normalized) {
        return normalized.substring(0, 3) + "******" + normalized.substring(normalized.length() - 4);
    }
}
