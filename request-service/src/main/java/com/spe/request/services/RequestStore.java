package com.spe.request.services;

import com.spe.request.exceptions.NotFoundException;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.models.storage.Stored;
import com.spe.request.models.storage.Updated;
import com.spe.request.repository.StorageRepository;
import com.spe.request.services.domain.Keys;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/**
 * Reads and writes requests. IDs that are not request keys are "not found", so no request
 * endpoint can be used to read or change any other kind of record.
 */
@Service
public class RequestStore {

    public static final String COLLECTION = "request";

    private final StorageRepository storage;

    public RequestStore(StorageRepository storage) {
        this.storage = storage;
    }

    public Stored<EmergencyRequest> getDoc(String id) {
        requireRequestKey(id);
        return storage.get(id, EmergencyRequest.class);
    }

    public EmergencyRequest get(String id) {
        return getDoc(id).value();
    }

    public Updated<EmergencyRequest> update(String id, Function<EmergencyRequest, Optional<EmergencyRequest>> change) {
        requireRequestKey(id);
        return storage.update(id, EmergencyRequest.class, change);
    }

    private static void requireRequestKey(String id) {
        if (!Keys.isKeyOf(id, COLLECTION)) {
            throw new NotFoundException("no such request");
        }
    }
}
