package com.spe.request.models.api;

import java.util.List;

/** GET /handovers. partial: a shard could not answer, so some handovers may be missing. */
public record HandoverList(List<Handover> handovers, boolean partial, boolean truncated) {}
