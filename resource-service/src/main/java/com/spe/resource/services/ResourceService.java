package com.spe.resource.services;

import com.spe.resource.config.AppProperties;
import com.spe.resource.exceptions.ApiException;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.models.accounts.Location;
import com.spe.resource.models.enums.RequestType;
import com.spe.resource.models.enums.ResourceStatus;
import com.spe.resource.models.resources.CreateResourceRequest;
import com.spe.resource.models.resources.Resource;
import com.spe.resource.models.resources.ResourceList;
import com.spe.resource.models.resources.UpdateResourceRequest;
import com.spe.resource.models.storage.QueryResult;
import com.spe.resource.models.storage.Stored;
import com.spe.resource.repository.StorageRepository;
import com.spe.resource.security.AuthUser;
import com.spe.resource.services.domain.Geohash;
import com.spe.resource.services.domain.Keys;
import com.spe.resource.services.domain.Quantities;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** An organisation's stock: register (R6), update (R7), list (R8), view (R9), remove (R10). */
@Service
public class ResourceService {

    private static final String COLLECTION = "resource";

    private final StorageRepository storage;
    private final JsonMapper json;
    private final Clock clock;
    private final MedicineCatalogue medicines;
    private final int queryLimit;

    public ResourceService(StorageRepository storage, JsonMapper json, Clock clock, MedicineCatalogue medicines,
                           AppProperties props) {
        this.storage = storage;
        this.json = json;
        this.clock = clock;
        this.medicines = medicines;
        this.queryLimit = props.storage().queryLimit();
    }

    /** R6. The key carries the home cell, so the resource is stored on its region's shard. */
    public Map<String, Object> create(AuthUser org, CreateResourceRequest req) {
        RequestType type = resourceType(req.type());
        Quantities.Quantity qty = Quantities.normalise(type, req.totalQuantity(), req.measuringMetric());
        MedicineCatalogue.Medicine medicine = medicines.itemFor(type, req.item());
        String cell = Geohash.encode(req.lat(), req.lng());
        String id = Keys.newKey(COLLECTION, cell);

        Resource r = new Resource();
        r.setResourceId(id);
        r.setProviderOrgId(org.id());
        r.setType(type);
        if (medicine != null) {
            r.setItem(medicine.id());
            r.setItemName(medicine.name());
        }
        r.setMobile(req.isMobile());
        r.setLocation(new Location(req.lat(), req.lng(), cell, req.place()));
        r.setTotalQuantity(qty.amount());
        r.setQuantityAvailable(qty.amount());
        r.setMeasuringMetric(qty.unit());
        r.setStatus(ResourceStatus.AVAILABLE);
        r.setCreatedAt(clock.instant().truncatedTo(ChronoUnit.MILLIS));
        return view(storage.create(id, r));
    }

    /**
     * R7. Deactivating stops new matches; reservations already made are still honoured.
     * Reactivating restores AVAILABLE or DEPLETED from the stock left. Only mobile resources move.
     */
    public Map<String, Object> update(AuthUser org, String id, UpdateResourceRequest req) {
        requireResourceKey(id);
        if (req.moves() && (req.lat() == null || req.lng() == null)) {
            throw ApiException.badRequest("lat and lng must be given together");
        }
        return view(storage.update(id, Resource.class, r -> {
            requireOwner(org, r);
            if (r.getRemovedAt() != null) {
                throw ApiException.conflict("this resource was removed");
            }
            boolean changed = applyActive(r, req.active());
            if (req.moves()) {
                if (!r.isMobile()) {
                    throw ApiException.badRequest("a stationary resource cannot move");
                }
                Location loc = new Location(req.lat(), req.lng(), Geohash.encode(req.lat(), req.lng()), req.place());
                if (!loc.equals(r.getLocation())) {
                    r.setLocation(loc);
                    changed = true;
                }
            }
            return changed ? Optional.of(r) : Optional.empty();
        }).doc());
    }

    /**
     * R8. Resources are stored by region, so this asks every shard (filtering on the owner index).
     * If a shard is down the list comes back marked partial instead of failing.
     */
    public ResourceList list(AuthUser org, String status, String type) {
        Map<String, Object> filter = new LinkedHashMap<>();
        filter.put("indexes.collection", COLLECTION);
        filter.put("indexes.provider_org_id", org.id());
        if (status != null) {
            filter.put("indexes.status", parseStatus(status).name());
        }
        if (type != null) {
            filter.put("indexes.type", resourceType(type).name());
        }
        QueryResult<Resource> res = storage.query(filter, queryLimit, Resource.class);
        return new ResourceList(res.docs().stream().filter(d -> d.value().getRemovedAt() == null).map(this::view).toList(),
                res.partial(), res.truncated());
    }

    /**
     * R10. Takes a resource out of the inventory for good, if nothing depends on it now: no stock
     * reserved for active requests, no guests checked in (otherwise deactivate it, which stops new
     * matches but honours those). Checked and done in one version-checked write, so a match landing
     * at the same moment either wins (and removal is refused) or finds it gone. The record stays,
     * INACTIVE and hidden from the list, so past handovers keep showing in the history.
     */
    public void remove(AuthUser org, String id) {
        requireResourceKey(id);
        storage.update(id, Resource.class, r -> {
            requireOwner(org, r);
            if (r.getRemovedAt() != null) {
                return Optional.empty();
            }
            if (!r.getReservations().isEmpty()) {
                throw ApiException.conflict("some of it is promised to active requests; deactivate it to stop new ones");
            }
            if (!r.getOccupants().isEmpty()) {
                throw ApiException.conflict("guests are still checked in here; check them out first");
            }
            r.setRemovedAt(clock.instant().truncatedTo(ChronoUnit.MILLIS));
            r.setStatus(ResourceStatus.INACTIVE);
            return Optional.of(r);
        });
    }

    /** R9. Owner only. */
    public Map<String, Object> get(AuthUser org, String id) {
        requireResourceKey(id);
        Stored<Resource> doc = storage.get(id, Resource.class);
        requireOwner(org, doc.value());
        return view(doc);
    }

    private static boolean applyActive(Resource r, Boolean active) {
        if (active == null) {
            return false;
        }
        ResourceStatus next = active
                ? ResourceStatus.derive(ResourceStatus.AVAILABLE, r.getQuantityAvailable())
                : ResourceStatus.INACTIVE;
        boolean isActive = r.getStatus() != ResourceStatus.INACTIVE;
        if (active == isActive) {
            return false; // already in the wanted state
        }
        r.setStatus(next);
        return true;
    }

    /** /resources/{id} only ever reads resources: any other key (a user, say) is simply not found. */
    private static void requireResourceKey(String id) {
        boolean ok;
        try {
            ok = Keys.collectionOf(id).equals(COLLECTION);
        } catch (IllegalArgumentException e) {
            ok = false;
        }
        if (!ok) {
            throw new NotFoundException("no such resource");
        }
    }

    private static void requireOwner(AuthUser org, Resource r) {
        if (!org.id().equals(r.getProviderOrgId())) {
            throw ApiException.forbidden("not your resource");
        }
    }

    private static RequestType resourceType(String raw) {
        try {
            RequestType t = RequestType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            if (t.isResourceType()) {
                return t;
            }
        } catch (IllegalArgumentException e) {
            // fall through
        }
        throw ApiException.badRequest("type must be WATER, FOOD, MEDICINE or SHELTER");
    }

    private static ResourceStatus parseStatus(String raw) {
        try {
            return ResourceStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("status must be AVAILABLE, DEPLETED or INACTIVE");
        }
    }

    /** The resource plus version and updatedAt (version lets a client see that something changed). */
    @SuppressWarnings("unchecked")
    private Map<String, Object> view(Stored<Resource> doc) {
        Map<String, Object> v = json.convertValue(doc.value(), Map.class);
        v.put("version", doc.version());
        v.put("updatedAt", doc.updatedAt());
        return v;
    }
}
