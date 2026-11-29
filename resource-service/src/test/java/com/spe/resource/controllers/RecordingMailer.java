package com.spe.resource.controllers;

import com.spe.resource.services.mail.MailFailedException;
import com.spe.resource.services.mail.Mailer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Stands in for the SMTP server: keeps every email, or fails like a server that is down. */
class RecordingMailer implements Mailer {

    record Mail(String to, String subject, String body) {}

    final List<Mail> sent = Collections.synchronizedList(new ArrayList<>());
    volatile boolean down;

    @Override
    public void send(String to, String subject, String body) {
        if (down) {
            throw new MailFailedException("smtp down", null);
        }
        sent.add(new Mail(to, subject, body));
    }

    void reset() {
        sent.clear();
        down = false;
    }

    /** The 6-digit code in the last email. */
    String lastCode() {
        Matcher m = Pattern.compile("\\b(\\d{6})\\b").matcher(sent.getLast().body());
        if (!m.find()) {
            throw new AssertionError("no code in the email");
        }
        return m.group(1);
    }
}
