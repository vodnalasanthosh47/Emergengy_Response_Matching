package com.spe.resource.models.accounts;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

/** A provider of resources (SCHEMA.md §4). Its key carries its home cell, so it is stored by region. */
@Getter
@Setter
public class Organisation extends Account {

    @JsonProperty("org_id")
    private String orgId;

    @Override
    public String id() {
        return orgId;
    }
}
