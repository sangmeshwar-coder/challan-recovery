package com.fortune4.challanrecovery.campaign.journey.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fortune4.challanrecovery.campaign.journey.enums.ExitKind;

/** All settings of a node. Only the fields that apply to the node type are used. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NodeConfig(
		String tag,
		String template,
		String language,
		Integer waitHours,
		Boolean checkPaymentSync,
		Map<String, List<String>> groups,
		List<Branch> branches,
		Integer retries,
		Integer retryGapHours,
		String flowId,
		ExitKind exitKind) {

	public NodeConfig {
		branches = branches == null ? List.of() : List.copyOf(branches);
	}

	public static NodeConfig empty() {
		return new NodeConfig(null, null, null, null, null, null, null, null, null, null, null);
	}
}
