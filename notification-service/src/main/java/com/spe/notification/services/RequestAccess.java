package com.spe.notification.services;

import com.spe.notification.exceptions.ApiException;
import com.spe.notification.exceptions.NotFoundException;
import com.spe.notification.models.records.RequestOwner;
import com.spe.notification.repository.StorageRepository;
import com.spe.notification.security.AuthUser;
import com.spe.notification.services.domain.Keys;
import org.springframework.stereotype.Service;

/** Whether a user may follow a request live: only the person who made it. */
@Service
public class RequestAccess {

    private final StorageRepository storage;

    public RequestAccess(StorageRepository storage) {
        this.storage = storage;
    }

    /** 404 for anything that is not an existing request, 403 for someone else's. */
    public void requireOwner(AuthUser user, String requestId) {
        if (!Keys.isKeyOf(requestId, "request")) {
            throw new NotFoundException("no such request");
        }
        String owner = storage.get(requestId, RequestOwner.class).value().userId();
        if (!user.id().equals(owner)) {
            throw ApiException.forbidden("not your request");
        }
    }
}
