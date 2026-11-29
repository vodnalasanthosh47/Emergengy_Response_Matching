package com.spe.resource.models.profile;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.spe.resource.models.enums.VolunteerStatus;

/** The volunteer's status after the toggle. */
public record DutyResponse(@JsonProperty("available_status") VolunteerStatus availableStatus) {}
