package com.spe.resource.services;

import com.spe.resource.exceptions.ApiException;
import com.spe.resource.models.enums.RequestType;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The fixed list of medicines and medical supplies (catalogue/medicines.json). A MEDICINE request
 * or stock names one entry by id, so matching pairs exactly the same medicine. The Resource and
 * Request services each ship a copy of the file; a test keeps the two identical.
 */
@Service
public class MedicineCatalogue {

    public record Medicine(String id, String name, String category) {}

    private final List<Medicine> all;
    private final Map<String, Medicine> byId = new LinkedHashMap<>();

    public MedicineCatalogue(JsonMapper json) {
        try (InputStream in = getClass().getResourceAsStream("/catalogue/medicines.json")) {
            if (in == null) {
                throw new IllegalStateException("catalogue/medicines.json is missing");
            }
            all = List.copyOf(json.readValue(in, new TypeReference<List<Medicine>>() {}));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        all.forEach(m -> byId.put(m.id(), m));
    }

    public List<Medicine> all() {
        return all;
    }

    /**
     * The medicine a request or resource of {@code type} names: required for MEDICINE and from
     * this list, null for every other type (which must not name one).
     */
    public Medicine itemFor(RequestType type, String item) {
        boolean given = item != null && !item.isBlank();
        if (type != RequestType.MEDICINE) {
            if (given) {
                throw ApiException.badRequest("only medicines name an item");
            }
            return null;
        }
        if (!given) {
            throw ApiException.badRequest("choose which medicine");
        }
        Medicine m = byId.get(item.trim());
        if (m == null) {
            throw ApiException.badRequest("that medicine isn't in the list");
        }
        return m;
    }
}
