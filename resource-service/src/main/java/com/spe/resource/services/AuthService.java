package com.spe.resource.services;

import com.spe.resource.exceptions.ApiException;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.models.accounts.Account;
import com.spe.resource.models.accounts.Location;
import com.spe.resource.models.accounts.Organisation;
import com.spe.resource.models.accounts.User;
import com.spe.resource.models.accounts.Volunteer;
import com.spe.resource.models.auth.AuthResponse;
import com.spe.resource.models.auth.LoginRequest;
import com.spe.resource.models.auth.RegisterRequest;
import com.spe.resource.models.enums.AccountType;
import com.spe.resource.models.enums.VolunteerStatus;
import com.spe.resource.repository.StorageRepository;
import com.spe.resource.security.JwtService;
import com.spe.resource.services.domain.Geohash;
import com.spe.resource.services.domain.Keys;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Registration (R1) and login (R3). */
@Service
public class AuthService {

    private static final String BAD_LOGIN = "invalid email or password";

    private final StorageRepository storage;
    private final EmailClaimService emails;
    private final PasswordEncoder passwords;
    private final JwtService tokens;
    private final Clock clock;
    /** Checked against when the email is unknown, so a failed login always costs one bcrypt. */
    private final String dummyHash;

    public AuthService(StorageRepository storage, EmailClaimService emails, PasswordEncoder passwords,
                       JwtService tokens, Clock clock) {
        this.storage = storage;
        this.emails = emails;
        this.passwords = passwords;
        this.tokens = tokens;
        this.clock = clock;
        this.dummyHash = passwords.encode("not-a-real-password");
    }

    /**
     * Builds the account (checking type-specific fields first), claims the email, then creates
     * the record. The claim comes first so two registrations with one email cannot both succeed.
     */
    public AuthResponse register(RegisterRequest req) {
        AccountType type = req.userType();
        if (req.lat() == null || req.lng() == null) {
            throw ApiException.badRequest("an address (lat and lng) is required");
        }
        String cell = Geohash.encode(req.lat(), req.lng());
        String id = Keys.newKey(type.jsonName(), cell); // the cell is only used by organisations
        String email = req.email().trim().toLowerCase(Locale.ROOT);

        Account account = newAccount(type, id, req);
        fillCommon(account, req, email, cell);

        emails.claim(email, id);
        storage.create(id, account);
        return new AuthResponse(id, tokens.issue(id, type.jsonName(), account.getTokenVersion()));
    }

    /** Two single-shard reads: the email's claim, then the account it points to. */
    public AuthResponse login(LoginRequest req) {
        Account account;
        String id;
        try {
            id = emails.ownerOf(req.email());
            account = storage.get(id, AccountType.ofKey(id).modelClass()).value();
        } catch (NotFoundException e) {
            passwords.matches(req.password(), dummyHash); // same time as a wrong password
            throw ApiException.unauthorized(BAD_LOGIN);
        }
        if (!passwords.matches(req.password(), account.getPasswordHash())) {
            throw ApiException.unauthorized(BAD_LOGIN);
        }
        return new AuthResponse(id, tokens.issue(id, AccountType.ofKey(id).jsonName(), account.getTokenVersion()));
    }

    private static Account newAccount(AccountType type, String id, RegisterRequest req) {
        return switch (type) {
            case USER -> {
                User u = new User();
                u.setUserId(id);
                yield u;
            }
            case ORGANISATION -> {
                Organisation o = new Organisation();
                o.setOrgId(id);
                yield o;
            }
            case VOLUNTEER -> {
                if (req.totalCapacity() == null || !(req.totalCapacity() > 0)) {
                    throw ApiException.badRequest("totalCapacity must be positive for volunteers");
                }
                int seats = req.transportSeats() == null ? 0 : req.transportSeats();
                if (seats < 0) {
                    throw ApiException.badRequest("transportSeats must not be negative");
                }
                Volunteer v = new Volunteer();
                v.setVolunteerId(id);
                v.setTotalCapacity(req.totalCapacity());
                v.setCurrentCapacity(req.totalCapacity()); // nothing assigned yet
                v.setTransportSeats(seats);
                v.setAvailableStatus(VolunteerStatus.AVAILABLE);
                yield v;
            }
        };
    }

    private void fillCommon(Account a, RegisterRequest req, String email, String cell) {
        a.setName(req.name().trim());
        a.setEmail(email);
        a.setContact(req.contact().trim());
        a.setPasswordHash(passwords.encode(req.password()));
        a.setTokenVersion(1);
        a.setLocation(new Location(req.lat(), req.lng(), cell, req.place()));
        a.setCreatedAt(clock.instant().truncatedTo(ChronoUnit.MILLIS));
    }
}
