package com.spe.resource.models.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.spe.resource.models.accounts.Account;
import com.spe.resource.models.accounts.Organisation;
import com.spe.resource.models.accounts.User;
import com.spe.resource.models.accounts.Volunteer;
import com.spe.resource.services.domain.Keys;

/**
 * The three kinds of account. The JSON name ("user", ...) is also the role in the token and the
 * collection in the key.
 */
public enum AccountType {
    USER("user", User.class),
    VOLUNTEER("volunteer", Volunteer.class),
    ORGANISATION("organisation", Organisation.class);

    private final String name;
    private final Class<? extends Account> modelClass;

    AccountType(String name, Class<? extends Account> modelClass) {
        this.name = name;
        this.modelClass = modelClass;
    }

    @JsonValue
    public String jsonName() {
        return name;
    }

    public Class<? extends Account> modelClass() {
        return modelClass;
    }

    @JsonCreator
    public static AccountType fromName(String name) {
        for (AccountType t : values()) {
            if (t.name.equals(name)) {
                return t;
            }
        }
        throw new IllegalArgumentException("userType must be user, volunteer or organisation");
    }

    /** The type of the account a key belongs to; IllegalArgumentException if it is not an account. */
    public static AccountType ofKey(String key) {
        return fromName(Keys.collectionOf(key));
    }
}
