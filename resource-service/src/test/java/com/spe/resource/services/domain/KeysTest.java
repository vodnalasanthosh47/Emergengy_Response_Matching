package com.spe.resource.services.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class KeysTest {

    static final String UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    /** Resources and organisations are stored by region: the home cell is the routing token. */
    @Test
    void geoShardedKeysCarryTheHomeCell() {
        assertThat(Keys.newKey("resource", "tdr1w")).matches("resource:tdr1w:" + UUID);
        assertThat(Keys.newKey("organisation", "tdr1w")).matches("organisation:tdr1w:" + UUID);
        assertThatThrownBy(() -> Keys.newKey("resource", null)).isInstanceOf(IllegalArgumentException.class);
    }

    /** Users and volunteers are spread by their own ID: the token is the UUID's first 8 hex chars. */
    @Test
    void idHashedKeysUseTheUuidPrefix() {
        String k = Keys.newKey("volunteer", "ignored");
        assertThat(k).matches("volunteer:[0-9a-f]{8}:" + UUID);
        String[] parts = k.split(":");
        assertThat(parts[2]).startsWith(parts[1]);
        assertThat(Keys.newKey("user", null)).startsWith("user:");
        assertThat(Keys.newKey("user", null)).isNotEqualTo(Keys.newKey("user", null));
    }

    /** One record per email, whatever the case or surrounding spaces. */
    @Test
    void emailClaimIsDeterministic() {
        String k = Keys.emailClaim("Asha@Example.com");
        assertThat(k).matches("email:[0-9a-f]{8}:[0-9a-f]{64}");
        assertThat(k.split(":")[2]).startsWith(k.split(":")[1]);
        assertThat(Keys.emailClaim("  asha@example.COM ")).isEqualTo(k);
        assertThat(Keys.emailClaim("other@example.com")).isNotEqualTo(k);
        // same as `sha256sum`, so services in any language build the same key
        assertThat(k).isEqualTo("email:ea4e36a8:" + sha("asha@example.com"));
    }

    @Test
    void collectionOf() {
        assertThat(Keys.collectionOf("organisation:tdr1w:x")).isEqualTo("organisation");
    }

    static String sha(String s) throws RuntimeException {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
