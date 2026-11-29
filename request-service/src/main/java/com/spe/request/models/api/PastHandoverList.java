package com.spe.request.models.api;

import java.util.List;

/** GET /handovers/history, newest first. partial: a shard could not answer. */
public record PastHandoverList(List<PastHandover> handovers, boolean partial, boolean truncated) {}
