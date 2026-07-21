package com.credx.dispatchhub.util;

import java.util.regex.Pattern;

/**
 * Normalizes human-typed phone numbers into strict E.164 format
 * (e.g. "+14155552671") before they are persisted.
 *
 * <p>RegisterRequest.phoneNumber only performs a loose format check
 * (digits + common separators). This class is where the actual
 * E.164 contract is enforced, so every stored phone number - regardless
 * of how the caller typed it in - ends up in the same canonical shape
 * that the rest of the system (seed data, SMS integrations, etc.)
 * already assumes.
 *
 * <p>Assumption: any 10-digit number with no country code is treated as
 * a North American number and gets "+1" prepended. This matches the
 * demo/seed data (all +1 numbers) and is called out explicitly here
 * since it's a real product decision, not a universal phone-numbering
 * fact - a future internationalization pass should collect the user's
 * country instead of guessing.
 */
public final class PhoneNumberNormalizer {

    private static final Pattern E164 = Pattern.compile("^\\+[1-9]\\d{9,14}$");
    private static final Pattern NON_DIGITS = Pattern.compile("[^0-9]");

    private PhoneNumberNormalizer() {
    }

    /**
     * @param rawInput the phone number as typed by the user, e.g. "(415) 555-2671",
     *                 "415-555-2671", "4155552671", or "+14155552671"
     * @return the normalized E.164 number, e.g. "+14155552671"
     * @throws IllegalArgumentException if the input can't be normalized into a
     *                                   valid E.164 number
     */
    public static String normalize(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            throw new IllegalArgumentException("Phone number is required");
        }

        boolean hadLeadingPlus = rawInput.trim().startsWith("+");
        String digitsOnly = NON_DIGITS.matcher(rawInput).replaceAll("");

        String candidate;
        if (hadLeadingPlus) {
            candidate = "+" + digitsOnly;
        } else if (digitsOnly.length() == 10) {
            // Bare 10-digit local number, e.g. "4155552671" -> assume North America.
            candidate = "+1" + digitsOnly;
        } else if (digitsOnly.length() == 11 && digitsOnly.startsWith("1")) {
            // "14155552671" typed without a leading '+'.
            candidate = "+" + digitsOnly;
        } else {
            // Anything else (e.g. a non-NA number typed without '+') - don't
            // guess a country code, just try it as-is and let validation reject it.
            candidate = "+" + digitsOnly;
        }

        if (!E164.matcher(candidate).matches()) {
            throw new IllegalArgumentException(
                    "Could not parse \"" + rawInput + "\" as a valid phone number. "
                            + "Please include a country code, e.g. +14155552671.");
        }

        return candidate;
    }
}
