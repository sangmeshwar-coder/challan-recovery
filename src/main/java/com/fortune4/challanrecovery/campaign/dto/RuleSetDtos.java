package com.fortune4.challanrecovery.campaign.dto;

import tools.jackson.databind.JsonNode;

import java.time.Instant;

public final class RuleSetDtos {
    private RuleSetDtos() {}

    public record SaveRequest(String name, String description, JsonNode rules) {}

    public record Summary(Long id, String name, String description, Instant updatedAt) {}

    public record Detail(Long id, String name, String description, JsonNode rules) {}
}