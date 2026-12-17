package com.fortune4.challanrecovery.campaign.journey.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One row of a decision. First matching branch wins; a branch with no condition is the
 * "else" branch. afterDays = earliest day of the cycle on which the target runs.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Branch(String label, Condition when, String to, Integer afterDays, Fallback fallback) {
}
