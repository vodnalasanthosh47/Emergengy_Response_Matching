package com.spe.notification.security;

/** Where the auth filter learns an account's current tokenVersion. */
public interface TokenVersions {

    /** The account's current tokenVersion. NotFoundException if the account is gone. */
    long current(String accountId);
}
