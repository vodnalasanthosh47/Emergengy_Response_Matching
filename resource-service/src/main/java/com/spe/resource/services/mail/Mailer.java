package com.spe.resource.services.mail;

/** Sends one plain-text email. Throws MailFailedException if the mail server would not take it. */
public interface Mailer {

    void send(String to, String subject, String body);
}
