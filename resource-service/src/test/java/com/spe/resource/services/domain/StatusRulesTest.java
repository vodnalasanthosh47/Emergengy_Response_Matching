package com.spe.resource.services.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.spe.resource.models.enums.RequestType;
import com.spe.resource.models.enums.ResourceStatus;
import com.spe.resource.models.enums.VolunteerStatus;
import org.junit.jupiter.api.Test;

class StatusRulesTest {

    @Test
    void resourceStatusFollowsStockUnlessInactive() {
        assertThat(ResourceStatus.derive(ResourceStatus.AVAILABLE, 5)).isEqualTo(ResourceStatus.AVAILABLE);
        assertThat(ResourceStatus.derive(ResourceStatus.AVAILABLE, 0)).isEqualTo(ResourceStatus.DEPLETED);
        assertThat(ResourceStatus.derive(ResourceStatus.DEPLETED, 3)).isEqualTo(ResourceStatus.AVAILABLE);
        assertThat(ResourceStatus.derive(ResourceStatus.INACTIVE, 9)).isEqualTo(ResourceStatus.INACTIVE);
    }

    @Test
    void volunteerStatusFollowsCapacityUnlessOffDuty() {
        assertThat(VolunteerStatus.derive(VolunteerStatus.AVAILABLE, 10)).isEqualTo(VolunteerStatus.AVAILABLE);
        assertThat(VolunteerStatus.derive(VolunteerStatus.AVAILABLE, 0)).isEqualTo(VolunteerStatus.OCCUPIED);
        assertThat(VolunteerStatus.derive(VolunteerStatus.OCCUPIED, 4)).isEqualTo(VolunteerStatus.AVAILABLE);
        assertThat(VolunteerStatus.derive(VolunteerStatus.UNAVAILABLE, 40)).isEqualTo(VolunteerStatus.UNAVAILABLE);
    }

    /** Only WATER, FOOD, MEDICINE and SHELTER can be registered as stock. */
    @Test
    void resourceTypes() {
        assertThat(RequestType.values()).filteredOn(RequestType::isResourceType)
                .containsExactly(RequestType.WATER, RequestType.FOOD, RequestType.MEDICINE, RequestType.SHELTER);
    }
}
