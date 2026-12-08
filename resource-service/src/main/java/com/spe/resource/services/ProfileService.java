package com.spe.resource.services;

import com.spe.resource.exceptions.ApiException;
import com.spe.resource.models.accounts.Account;
import com.spe.resource.models.accounts.Location;
import com.spe.resource.models.accounts.Volunteer;
import com.spe.resource.models.enums.AccountType;
import com.spe.resource.models.enums.VolunteerStatus;
import com.spe.resource.models.profile.DutyResponse;
import com.spe.resource.models.profile.UpdateProfileRequest;
import com.spe.resource.models.storage.Stored;
import com.spe.resource.models.storage.Updated;
import com.spe.resource.repository.StorageRepository;
import com.spe.resource.security.AuthUser;
import com.spe.resource.security.JwtService;
import com.spe.resource.security.TokenVersions;
import com.spe.resource.services.domain.Geohash;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** View and edit your own account (R4), and the volunteer duty toggle (R5). */
@Service
public class ProfileService {

    private final StorageRepository storage;
    private final PasswordEncoder passwords;
    private final JwtService tokens;
    private final TokenVersions versions;
    private final JsonMapper json;

    public ProfileService(StorageRepository storage, PasswordEncoder passwords, JwtService tokens,
                          TokenVersions versions, JsonMapper json) {
        this.storage = storage;
        this.passwords = passwords;
        this.tokens = tokens;
        this.versions = versions;
        this.json = json;
    }

    /** GET /me: the account without its secrets, plus updatedAt. */
    public Map<String, Object> view(AuthUser user) {
        return publicView(storage.get(user.id(), AccountType.ofKey(user.id()).modelClass()));
    }

    /**
     * PUT /me. Checks that need no stored data run first; the rest run inside the update, which
     * may re-run on a version conflict. A password change bumps tokenVersion (revoking older
     * tokens) and returns a fresh token.
     */
    public Map<String, Object> update(AuthUser user, UpdateProfileRequest req) {
        checkRequest(user, req);
        String newHash = req.changesPassword() ? passwords.encode(req.newPassword()) : null; // hash once, not per retry

        Updated<Account> result = updateAccount(user, a -> {
            boolean changed = applyBasics(a, req);
            changed |= applyLocation(a, req);
            if (a instanceof Volunteer v) {
                changed |= applyCapacity(v, req);
            }
            changed |= applyPassword(a, req, newHash);
            return changed ? Optional.of(a) : Optional.empty();
        });

        Map<String, Object> view = publicView(result.doc());
        if (req.changesPassword()) {
            long tv = result.doc().value().getTokenVersion();
            versions.remember(user.id(), tv); // this replica rejects old tokens at once
            view.put("token", tokens.issue(user.id(), user.role(), tv));
        }
        return view;
    }

    /** PUT /me/duty. Off duty stops new matches; tasks in progress carry on. */
    public DutyResponse setDuty(AuthUser user, boolean onDuty) {
        Updated<Volunteer> result = storage.update(user.id(), Volunteer.class, v -> {
            boolean offDuty = v.getAvailableStatus() == VolunteerStatus.UNAVAILABLE;
            if (onDuty == !offDuty) {
                return Optional.empty(); // already in the wanted state
            }
            v.setAvailableStatus(onDuty
                    ? VolunteerStatus.derive(VolunteerStatus.AVAILABLE, v.getCurrentCapacity())
                    : VolunteerStatus.UNAVAILABLE);
            return Optional.of(v);
        });
        return new DutyResponse(result.doc().value().getAvailableStatus());
    }

    private static void checkRequest(AuthUser user, UpdateProfileRequest req) {
        if (req.changesLocation() && (req.lat() == null || req.lng() == null)) {
            throw ApiException.badRequest("lat and lng must be given together");
        }
        if (req.changesPassword() && req.oldPassword() == null) {
            throw ApiException.badRequest("oldPassword is required to change the password");
        }
        if ((req.name() != null && req.name().isBlank()) || (req.contact() != null && req.contact().isBlank())) {
            throw ApiException.badRequest("name and contact must not be blank");
        }
        boolean volunteerFields = req.transportSeats() != null || req.totalCapacity() != null;
        if (volunteerFields && AccountType.ofKey(user.id()) != AccountType.VOLUNTEER) {
            throw ApiException.badRequest("only volunteers have transportSeats and totalCapacity");
        }
    }

    private static boolean applyBasics(Account a, UpdateProfileRequest req) {
        boolean changed = false;
        if (req.name() != null && !req.name().trim().equals(a.getName())) {
            a.setName(req.name().trim());
            changed = true;
        }
        if (req.contact() != null && !req.contact().trim().equals(a.getContact())) {
            a.setContact(req.contact().trim());
            changed = true;
        }
        if (req.pushToken() != null) {
            String token = req.pushToken().isBlank() ? null : req.pushToken().trim(); // blank clears it
            if (!Objects.equals(token, a.getPushToken())) {
                a.setPushToken(token);
                changed = true;
            }
        }
        return changed;
    }

    /** A new base location gets a new geoCell. The key (and so the shard) never changes. */
    private static boolean applyLocation(Account a, UpdateProfileRequest req) {
        if (!req.changesLocation()) {
            return false;
        }
        Location loc = new Location(req.lat(), req.lng(), Geohash.encode(req.lat(), req.lng()), req.place());
        if (loc.equals(a.getLocation())) {
            return false;
        }
        a.setLocation(loc);
        return true;
    }

    /**
     * Capacity already promised to active requests (total − current) cannot be taken away: the new
     * total must cover it, and what is left over becomes the new current capacity.
     */
    private static boolean applyCapacity(Volunteer v, UpdateProfileRequest req) {
        boolean changed = false;
        if (req.transportSeats() != null && req.transportSeats() != v.getTransportSeats()) {
            v.setTransportSeats(req.transportSeats());
            changed = true;
        }
        if (req.totalCapacity() != null && req.totalCapacity() != v.getTotalCapacity()) {
            double inUse = round(v.getTotalCapacity() - v.getCurrentCapacity());
            if (req.totalCapacity() < inUse) {
                throw ApiException.conflict("capacity in use: " + inUse + " kg is promised to active requests");
            }
            v.setTotalCapacity(req.totalCapacity());
            v.setCurrentCapacity(round(req.totalCapacity() - inUse));
            v.setAvailableStatus(VolunteerStatus.derive(v.getAvailableStatus(), v.getCurrentCapacity()));
            changed = true;
        }
        return changed;
    }

    /**
     * If the new password is already set, the change is done: most likely our own earlier
     * attempt landed but its reply was lost, and checking the old password now would wrongly fail.
     */
    private boolean applyPassword(Account a, UpdateProfileRequest req, String newHash) {
        if (!req.changesPassword() || passwords.matches(req.newPassword(), a.getPasswordHash())) {
            return false;
        }
        if (!passwords.matches(req.oldPassword(), a.getPasswordHash())) {
            throw ApiException.forbidden("old password is wrong");
        }
        a.setPasswordHash(newHash);
        a.setTokenVersion(a.getTokenVersion() + 1);
        return true;
    }

    @SuppressWarnings("unchecked")
    private Updated<Account> updateAccount(AuthUser user, Function<Account, Optional<Account>> change) {
        Class<Account> type = (Class<Account>) AccountType.ofKey(user.id()).modelClass();
        return storage.update(user.id(), type, change);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> publicView(Stored<? extends Account> doc) {
        Map<String, Object> view = json.convertValue(doc.value(), Map.class);
        view.remove("passwordHash");
        view.remove("tokenVersion");
        view.remove("passwordReset");
        view.put("updatedAt", doc.updatedAt());
        return view;
    }

    private static double round(double x) {
        return Math.round(x * 1000) / 1000.0;
    }
}
