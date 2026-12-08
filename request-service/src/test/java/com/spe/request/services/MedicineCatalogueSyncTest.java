package com.spe.request.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The Resource and Request services each ship catalogue/medicines.json. When both are checked out
 * side by side (local builds, Jenkins), they must be byte-for-byte the same, or stock and requests
 * could name medicines the other side doesn't know.
 */
class MedicineCatalogueSyncTest {

    private static final String FILE = "src/main/resources/catalogue/medicines.json";

    @Test
    void sameListAsTheResourceService() throws Exception {
        Path resourceCopy = Path.of("..", "resource-service", FILE);
        assumeTrue(Files.exists(resourceCopy), "resource-service is not checked out next to this module");
        assertThat(Files.readString(Path.of(FILE))).isEqualTo(Files.readString(resourceCopy));
    }
}
