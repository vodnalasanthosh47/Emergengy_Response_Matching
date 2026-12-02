package com.spe.request.services;

import com.spe.request.config.AppProperties;
import com.spe.request.exceptions.ApiException;
import com.spe.request.models.requests.EmergencyRequest;
import com.spe.request.repository.StorageRepository;
import com.spe.request.services.domain.Times;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/**
 * One-time codes for handovers (C7). The user's delivery_otp proves the right person got the goods;
 * the volunteer's pickup_otp proves the right volunteer collected them. After maxFailures wrong
 * guesses on a request, OTPs for it are locked for a while.
 */
@Service
public class OtpService {

    /** Which OTP of a request is being checked. */
    public enum Field {
        PICKUP(EmergencyRequest::getPickupOtp),
        DELIVERY(EmergencyRequest::getDeliveryOtp);

        private final Function<EmergencyRequest, String> read;

        Field(Function<EmergencyRequest, String> read) {
            this.read = read;
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final StorageRepository storage;
    private final Clock clock;
    private final int length;
    private final int maxFailures;
    private final Duration lock;
    private final RequestMetrics metrics;

    public OtpService(StorageRepository storage, Clock clock, AppProperties props, RequestMetrics metrics) {
        this.storage = storage;
        this.clock = clock;
        this.length = props.otp().length();
        this.maxFailures = props.otp().maxFailures();
        this.lock = props.otp().lock();
        this.metrics = metrics;
    }

    /** OTP_LENGTH random digits, leading zeros kept ("004719"). */
    public String generate() {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(random.nextInt(10));
        }
        return sb.toString();
    }

    /** 429 while locked; 400 for a wrong code (counting the failure); returns quietly if right. */
    public void verify(String requestId, Field field, String given) {
        EmergencyRequest r = storage.get(requestId, EmergencyRequest.class).value();
        Instant now = Times.now(clock);
        if (r.getOtpLockedUntil() != null && now.isBefore(r.getOtpLockedUntil())) {
            metrics.otpRejected(field, "locked");
            throw ApiException.tooManyRequests("too many wrong codes, try again later");
        }
        String expected = field.read.apply(r);
        if (expected != null && sameCode(expected, given)) {
            if (r.getOtpFailures() > 0) {
                storage.update(requestId, EmergencyRequest.class, v -> {
                    v.setOtpFailures(0);
                    return Optional.of(v);
                });
            }
            return;
        }
        storage.update(requestId, EmergencyRequest.class, v -> {
            v.setOtpFailures(v.getOtpFailures() + 1);
            if (v.getOtpFailures() >= maxFailures) {
                v.setOtpLockedUntil(now.plus(lock));
                v.setOtpFailures(0);
            }
            return Optional.of(v);
        });
        metrics.otpRejected(field, "wrong");
        throw ApiException.badRequest("invalid OTP");
    }

    /** Constant time: how long the check takes says nothing about how many digits were right. */
    private static boolean sameCode(String expected, String given) {
        return given != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }
}
