package com.cinema.booking.application;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/** Generates short, unambiguous uppercase ticket codes suitable for QR codes and manual entry. */
@Component
public class TicketCodeGenerator {

    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final int CODE_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    public String generate() {
        StringBuilder sb = new StringBuilder(4 + CODE_LENGTH);
        sb.append("CIN-");
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
