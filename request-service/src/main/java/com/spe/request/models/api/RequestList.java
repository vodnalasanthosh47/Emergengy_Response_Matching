package com.spe.request.models.api;

import java.util.List;
import java.util.Map;

/** A list of request views. partial: a shard was down. truncated: a shard had more than the limit. */
public record RequestList(List<Map<String, Object>> requests, boolean partial, boolean truncated) {}
