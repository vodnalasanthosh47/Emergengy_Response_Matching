package com.spe.resource.controllers;

import com.spe.resource.services.MedicineCatalogue;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fixed lists the forms offer. Public: the same for everyone, and it changes only with a release. */
@RestController
public class CatalogueController {

    private final MedicineCatalogue medicines;

    public CatalogueController(MedicineCatalogue medicines) {
        this.medicines = medicines;
    }

    @GetMapping("/catalogue/medicines")
    public ResponseEntity<List<MedicineCatalogue.Medicine>> medicines() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofHours(1))).body(medicines.all());
    }
}
