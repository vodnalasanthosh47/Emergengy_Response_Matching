package com.spe.resource.controllers;

import com.spe.resource.models.resources.CreateResourceRequest;
import com.spe.resource.models.resources.ResourceList;
import com.spe.resource.models.resources.UpdateResourceRequest;
import com.spe.resource.security.AuthUser;
import com.spe.resource.services.ResourceService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** An organisation's own stock. Organisations only (SecurityConfig). */
@RestController
@RequestMapping("/resources")
public class ResourceController {

    private final ResourceService resources;

    public ResourceController(ResourceService resources) {
        this.resources = resources;
    }

    /** 201 with the new resource. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateResourceRequest body) {
        return resources.create(AuthUser.from(jwt), body);
    }

    /** ?status=AVAILABLE|DEPLETED|INACTIVE and ?type=WATER|FOOD|MEDICINE|SHELTER are optional. */
    @GetMapping
    public ResourceList list(@AuthenticationPrincipal Jwt jwt,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String type) {
        return resources.list(AuthUser.from(jwt), status, type);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return resources.get(AuthUser.from(jwt), id);
    }

    /** 204. Refused (409) while stock is reserved or guests are checked in. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        resources.remove(AuthUser.from(jwt), id);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                                      @Valid @RequestBody UpdateResourceRequest body) {
        return resources.update(AuthUser.from(jwt), id, body);
    }
}
