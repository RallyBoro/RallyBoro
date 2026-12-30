package org.rallyboro.staffing;

import java.security.Principal;
import org.rallyboro.security.Access;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

@Controller
public class AdjustmentController {
  private final StaffingAdjustments adjustments;
  private final Access access;

  public AdjustmentController(StaffingAdjustments adjustments, Access access) {
    this.adjustments = adjustments;
    this.access = access;
  }

  @QueryMapping
  public StaffingAdjustments.Roster adjustmentRoster(Principal principal, @Argument StaffingAdjustments.Target target) {
    return adjustments.roster(access.actor(principal), target);
  }

  @MutationMapping
  public boolean adjustStaffing(Principal principal, @Argument StaffingAdjustments.Plan plan) {
    return adjustments.apply(access.actor(principal), plan);
  }
}
