package com.fortune4.challanrecovery.campaign.journey.dto;

import java.util.List;

public record JourneyDef(int version, int maxCycles, int cycleGapDays, String start, List<NodeDef> nodes) {

	public JourneyDef {
		nodes = nodes == null ? List.of() : List.copyOf(nodes);
	}

	public NodeDef node(String id) {
		return nodes.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null);
	}
}
