package com.fortune4.challanrecovery.campaign.journey.service;

import java.util.List;
import java.util.Map;

import com.fortune4.challanrecovery.campaign.journey.dto.Branch;
import com.fortune4.challanrecovery.campaign.journey.dto.Condition;
import com.fortune4.challanrecovery.campaign.journey.dto.Fallback;
import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.dto.NodeConfig;
import com.fortune4.challanrecovery.campaign.journey.dto.NodeDef;
import com.fortune4.challanrecovery.campaign.journey.enums.CondField;
import com.fortune4.challanrecovery.campaign.journey.enums.CondOp;
import com.fortune4.challanrecovery.campaign.journey.enums.ExitKind;
import com.fortune4.challanrecovery.campaign.journey.enums.FallbackCause;
import com.fortune4.challanrecovery.campaign.journey.enums.NodeType;
import com.fortune4.challanrecovery.campaign.journey.enums.StatusCode;

/** The journey every new campaign starts with (the "Plan the journey" mockup). Money in paise. */
public final class DefaultJourney {

	private DefaultJourney() {
	}
	
	public static JourneyDef build() {
		Map<String, List<String>> smsGroups = Map.of(
				"DELIVERED", List.of("DELIVRD"),
				"FAILED", List.of("UNDELIV", "REJECTD", "DND-BLOCKED", "INVALID-NO"),
				"EXPIRED", List.of("EXPIRED"));
		Map<String, List<String>> waGroups = Map.of(
				"DELIVERED", List.of("delivered"), "READ", List.of("read"), "FAILED", List.of("failed"));

		List<NodeDef> nodes = List.of(
				message("n_d0_sms", NodeType.SMS, "First reminder", "D0", "CHALLAN_PENDING_V2", "n_dec_sms"),

				new NodeDef("n_dec_sms", NodeType.DECISION, "SMS delivery status after up to 72 h", null,
						cfg("Decision", 72, true, smsGroups, List.of(
								new Branch("Delivered and unpaid", Condition.status(StatusCode.DELIVERED_UNPAID),
										"n_d3_wa", 3, new Fallback(FallbackCause.NOT_ON_WHATSAPP, "n_d3_sms2")),
								new Branch("Failed, rejected or expired", Condition.status(StatusCode.FAILED_OR_EXPIRED),
										"n_d1_wa", 1, new Fallback(FallbackCause.NOT_ON_WHATSAPP, "n_amt_500")),
								new Branch("Paid (any time)", Condition.status(StatusCode.PAID),
										"n_paid_sms", null, null)))),

				message("n_d3_wa", NodeType.WHATSAPP, "Challan details + pay buttons", "D3", "CHALLAN_DETAILS_PAY_V1", "n_dec_wa"),
				message("n_d3_sms2", NodeType.SMS, "Second SMS", "D3", "CHALLAN_PENDING_V2", "n_dec_wa"),
				message("n_d1_wa", NodeType.WHATSAPP, "Same message on WhatsApp", "D1", "CHALLAN_DETAILS_PAY_V1", "n_dec_wa"),

				new NodeDef("n_amt_500", NodeType.DECISION, "Total pending ₹500 or more?", null,
						cfg("Decision", null, null, null, List.of(
								new Branch("Yes", Condition.field(CondField.TOTAL_PENDING_PAISE, CondOp.GTE, 50_000L),
										"n_d7_call", null, null),
								new Branch("No", null, "n_exit_stop", null, null)))),

				new NodeDef("n_dec_wa", NodeType.DECISION, "WhatsApp status after up to 96 h", null,
						cfg("Decision", 96, true, waGroups, List.of(
								new Branch("Not delivered or not read", Condition.status(StatusCode.NOT_DELIVERED_OR_NOT_READ),
										"n_amt_1000", null, null),
								new Branch("Read, not paid", Condition.status(StatusCode.READ_UNPAID),
										"n_amt_1000", null, null),
								new Branch("Paid (any time)", Condition.status(StatusCode.PAID),
										"n_paid_wa", null, null)))),

				new NodeDef("n_amt_1000", NodeType.DECISION, "Total pending ₹1,000 or more?", null,
						cfg("Decision", null, null, null, List.of(
								new Branch("Yes", Condition.field(CondField.TOTAL_PENDING_PAISE, CondOp.GTE, 100_000L),
										"n_d7_call", 7, null),
								new Branch("No", null, "n_d15_wa", 15, null)))),

				new NodeDef("n_d7_call", NodeType.BOT_CALL, "Voice reminder", "n_cycle_end",
						new NodeConfig("D7", null, "REGISTRY", null, null, null, null, 2, 4, null, null)),

				message("n_d15_wa", NodeType.WHATSAPP, "Second reminder, no call", "D15", "CHALLAN_DETAILS_PAY_V1", "n_d15_sms"),
				message("n_d15_sms", NodeType.SMS, "Second reminder, no call", "D15", "CHALLAN_PENDING_V2", "n_cycle_end"),

				exit("n_cycle_end", "Still unpaid: joins next month's cycle", ExitKind.NEXT_CYCLE),
				exit("n_paid_sms", "Exit: all reminders stop", ExitKind.PAID),
				exit("n_paid_wa", "Exit: all reminders stop", ExitKind.PAID),
				exit("n_exit_stop", "Exit: stop", ExitKind.STOP));

		return new JourneyDef(1, 6, 30, "n_d0_sms", nodes);
	}

//	public static JourneyDef build() {
//		List<NodeDef> nodes = List.of(
//				message("n_d0_sms", NodeType.SMS, "First reminder", "D0", "CHALLAN_PENDING_V2", "n_dec_sms"),
//
//				new NodeDef("n_dec_sms", NodeType.DECISION, "SMS delivery status after up to 72 h", null,
//						cfg("Decision", 72, true,
//								Map.of("DELIVERED", List.of("DELIVRD"),
//										"FAILED", List.of("UNDELIV", "REJECTD", "DND-BLOCKED", "INVALID-NO"),
//										"EXPIRED", List.of("EXPIRED")),
//								List.of(
//										new Branch("Delivered and unpaid", Condition.status(StatusCode.DELIVERED_UNPAID),
//												"n_d3_wa", 3, new Fallback(FallbackCause.NOT_ON_WHATSAPP, "n_d3_sms2")),
//										new Branch("Failed, rejected or expired", Condition.status(StatusCode.FAILED_OR_EXPIRED),
//												"n_d1_wa", 1, new Fallback(FallbackCause.NOT_ON_WHATSAPP, "n_amt_500")),
//										new Branch("Paid (any time)", Condition.status(StatusCode.PAID),
//												"n_exit_paid", null, null)))),
//
//				message("n_d3_wa", NodeType.WHATSAPP, "Challan details + pay buttons", "D3", "CHALLAN_DETAILS_PAY_V1", "n_dec_wa"),
//				message("n_d3_sms2", NodeType.SMS, "Second SMS", "D3", "CHALLAN_PENDING_V2", "n_dec_wa"),
//				message("n_d1_wa", NodeType.WHATSAPP, "Same message on WhatsApp", "D1", "CHALLAN_DETAILS_PAY_V1", "n_dec_wa"),
//
//				new NodeDef("n_amt_500", NodeType.DECISION, "Total pending ₹500 or more?", null,
//						cfg("Decision", null, null, null,
//								List.of(
//										new Branch("Yes", Condition.field(CondField.TOTAL_PENDING_PAISE, CondOp.GTE, 50_000L),
//												"n_d7_call", null, null),
//										new Branch("No", null, "n_exit_stop", null, null)))),
//
//				new NodeDef("n_dec_wa", NodeType.DECISION, "WhatsApp status after up to 96 h", null,
//						cfg("Decision", 96, true,
//								Map.of("DELIVERED", List.of("delivered"), "READ", List.of("read"), "FAILED", List.of("failed")),
//								List.of(
//										new Branch("Not delivered or not read", Condition.status(StatusCode.NOT_DELIVERED_OR_NOT_READ),
//												"n_amt_1000", null, null),
//										new Branch("Read, not paid", Condition.status(StatusCode.READ_UNPAID),
//												"n_amt_1000", null, null),
//										new Branch("Paid (any time)", Condition.status(StatusCode.PAID),
//												"n_exit_paid", null, null)))),
//
//				new NodeDef("n_amt_1000", NodeType.DECISION, "Total pending ₹1,000 or more?", null,
//						cfg("Decision", null, null, null,
//								List.of(
//										new Branch("Yes", Condition.field(CondField.TOTAL_PENDING_PAISE, CondOp.GTE, 100_000L),
//												"n_d7_call", 7, null),
//										new Branch("No", null, "n_d15_wa", 15, null)))),
//
//				new NodeDef("n_d7_call", NodeType.BOT_CALL, "Voice reminder", "n_cycle_end",
//						new NodeConfig("D7", null, "REGISTRY", null, null, null, null, 2, 4, null, null)),
//
//				message("n_d15_wa", NodeType.WHATSAPP, "Second reminder, no call", "D15", "CHALLAN_DETAILS_PAY_V1", "n_d15_sms"),
//				message("n_d15_sms", NodeType.SMS, "Second reminder, no call", "D15", "CHALLAN_PENDING_V2", "n_cycle_end"),
//
//				exit("n_cycle_end", "Still unpaid: joins next month's cycle", ExitKind.NEXT_CYCLE),
//				exit("n_exit_paid", "Exit: all reminders stop", ExitKind.PAID),
//				exit("n_exit_stop", "Exit: stop", ExitKind.STOP));
//
//		return new JourneyDef(1, 6, 30, "n_d0_sms", nodes);
//	}

	private static NodeDef message(String id, NodeType type, String label, String tag, String template, String next) {
		return new NodeDef(id, type, label, next,
				new NodeConfig(tag, template, null, null, null, null, null, null, null, null, null));
	}

	private static NodeDef exit(String id, String label, ExitKind kind) {
		return new NodeDef(id, NodeType.EXIT, label, null,
				new NodeConfig(null, null, null, null, null, null, null, null, null, null, kind));
	}

	private static NodeConfig cfg(String tag, Integer waitHours, Boolean checkSync,
			Map<String, List<String>> groups, List<Branch> branches) {
		return new NodeConfig(tag, null, null, waitHours, checkSync, groups, branches, null, null, null, null);
	}
}
