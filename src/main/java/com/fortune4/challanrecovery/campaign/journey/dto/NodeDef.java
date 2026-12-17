package com.fortune4.challanrecovery.campaign.journey.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fortune4.challanrecovery.campaign.journey.enums.NodeType;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NodeDef(String id, NodeType type, String label, String next, NodeConfig config) {

	public NodeDef {
		config = config == null ? NodeConfig.empty() : config;
	}
}
