package com.spe.resource.security;

/** Where the auth filter learns an account's current tokenVersion. */
public interface TokenVersions {

    /** The account's current tokenVersion. NotFoundException if the account is gone. */
    long current(String accountId);

    /** Records a version this replica has just written (after a password change). */
    void remember(String accountId, long tokenVersion);
}
