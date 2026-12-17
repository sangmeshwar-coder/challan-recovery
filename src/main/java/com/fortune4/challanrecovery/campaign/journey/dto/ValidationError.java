package com.fortune4.challanrecovery.campaign.journey.dto;

/** nodeId is null for errors about the journey as a whole. */
public record ValidationError(String nodeId, String message) {
}
