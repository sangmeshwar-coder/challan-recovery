package com.fortune4.challanrecovery.imports.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PortalPage(List<PortalChallan> data, @JsonProperty("next_cursor") String nextCursor,
		@JsonProperty("has_more") boolean hasMore) {
}