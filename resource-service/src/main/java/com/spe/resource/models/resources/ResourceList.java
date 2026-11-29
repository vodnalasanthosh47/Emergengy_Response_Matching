package com.spe.resource.models.resources;

import java.util.List;
import java.util.Map;

/**
 * GET /resources. partial: a shard was down, so some resources may be missing. truncated: a shard
 * had more than the query limit.
 */
public record ResourceList(List<Map<String, Object>> resources, boolean partial, boolean truncated) {}
