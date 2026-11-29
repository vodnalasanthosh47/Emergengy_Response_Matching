package com.spe.resource.services.mail;

/** The email could not be handed to the mail server. */
public class MailFailedException extends RuntimeException {
    public MailFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
