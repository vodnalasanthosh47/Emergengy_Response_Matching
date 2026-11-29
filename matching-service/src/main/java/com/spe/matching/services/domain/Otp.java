package com.spe.matching.services.domain;

import java.security.SecureRandom;

/** One-time codes (C7 genOtp): random digits from a secure generator, leading zeros kept. */
public final class Otp {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Otp() {}

    public static String generate(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        return sb.toString();
    }
}
