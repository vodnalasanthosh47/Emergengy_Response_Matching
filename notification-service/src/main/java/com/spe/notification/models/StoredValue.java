package com.spe.notification.models;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Base for record values that other services also write (accounts, resources). Fields the
 * subclass does not know are kept in {@code extra} and written back unchanged, so saving a record
 * never erases data another service put there.
 */
public abstract class StoredValue {

    private final Map<String, Object> extra = new LinkedHashMap<>();

    @JsonAnySetter
    public void putExtra(String field, Object value) {
        extra.put(field, value);
    }

    @JsonAnyGetter
    public Map<String, Object> getExtra() {
        return extra;
    }
}
