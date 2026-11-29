package com.spe.matching.services.matching;

import com.spe.matching.models.requests.Allocation;
import java.util.List;

/**
 * A proposed match, before anything is reserved: how much to take from which resources, which
 * volunteer goes (null for a shelter booking), and the load that volunteer takes on.
 */
public record MatchPlan(List<Allocation> allocations, String volunteerId, double load) {}
