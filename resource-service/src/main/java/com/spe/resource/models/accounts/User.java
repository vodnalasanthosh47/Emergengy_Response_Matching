package com.spe.resource.models.accounts;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/** Someone who asks for help (SCHEMA.md §5). */
@Getter
@Setter
public class User extends Account {

    @JsonProperty("user_id")
    private String userId;

    @Override
    public String id() {
        return userId;
    }
}
