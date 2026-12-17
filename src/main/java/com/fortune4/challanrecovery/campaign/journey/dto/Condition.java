package com.fortune4.challanrecovery.campaign.journey.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fortune4.challanrecovery.campaign.journey.enums.CondField;
import com.fortune4.challanrecovery.campaign.journey.enums.CondOp;
import com.fortune4.challanrecovery.campaign.journey.enums.StatusCode;

/**
 * Either a status check (status set) or a field check (field, op, value set).
 * Money values are in paise.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Condition(StatusCode status, CondField field, CondOp op, Long value) {

	public static Condition status(StatusCode s) {
		return new Condition(s, null, null, null);
	}

	public static Condition field(CondField f, CondOp op, long value) {
		return new Condition(null, f, op, value);
	}
}
