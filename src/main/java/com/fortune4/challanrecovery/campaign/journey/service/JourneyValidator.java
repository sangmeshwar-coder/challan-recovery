package com.fortune4.challanrecovery.campaign.journey.service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.fortune4.challanrecovery.campaign.journey.dto.Branch;
import com.fortune4.challanrecovery.campaign.journey.dto.Condition;
import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.dto.NodeConfig;
import com.fortune4.challanrecovery.campaign.journey.dto.NodeDef;
import com.fortune4.challanrecovery.campaign.journey.dto.ValidationError;
import com.fortune4.challanrecovery.campaign.journey.enums.StatusCode;

/** Pure checks, no Spring. Returns an empty list when the journey is valid. */
public final class JourneyValidator {

	private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,40}");

	private JourneyValidator() {
	}

	public static List<ValidationError> validate(JourneyDef j) {
		List<ValidationError> errs = new ArrayList<>();
		if (j == null || j.nodes().isEmpty()) {
			errs.add(new ValidationError(null, "Journey has no steps"));
			return errs;
		}
		if (j.maxCycles() < 1 || j.maxCycles() > 12) {
			errs.add(new ValidationError(null, "Max cycles must be between 1 and 12"));
		}
		if (j.cycleGapDays() < 1 || j.cycleGapDays() > 90) {
			errs.add(new ValidationError(null, "Days between cycles must be between 1 and 90"));
		}

		Map<String, NodeDef> byId = new LinkedHashMap<>();
		for (NodeDef n : j.nodes()) {
			if (n.id() == null || !ID.matcher(n.id()).matches()) {
				errs.add(new ValidationError(n.id(), "Step id must be 1-40 characters: a-z, 0-9, underscore"));
				continue;
			}
			if (byId.put(n.id(), n) != null) {
				errs.add(new ValidationError(n.id(), "Duplicate step id"));
			}
			if (n.type() == null) {
				errs.add(new ValidationError(n.id(), "Step type is missing"));
			}
		}
		if (j.start() == null || !byId.containsKey(j.start())) {
			errs.add(new ValidationError(null, "Start step does not exist"));
		}

		for (NodeDef n : byId.values()) {
			if (n.type() != null) {
				checkNode(n, byId, errs);
			}
		}

		if (errs.isEmpty()) {
			checkGraph(j, byId, errs);
		}
		return errs;
	}

	private static void checkNode(NodeDef n, Map<String, NodeDef> byId, List<ValidationError> errs) {
		NodeConfig c = n.config();
		switch (n.type()) {
		case SMS, WHATSAPP -> {
			if (blank(c.template())) {
				err(errs, n, "Choose a template");
			}
			needNext(n, byId, errs);
		}
		case BOT_CALL -> {
			if (c.retries() != null && (c.retries() < 0 || c.retries() > 5)) {
				err(errs, n, "Retries must be between 0 and 5");
			}
			if (c.retryGapHours() != null && (c.retryGapHours() < 1 || c.retryGapHours() > 48)) {
				err(errs, n, "Retry gap must be between 1 and 48 hours");
			}
			needNext(n, byId, errs);
		}
		case WAIT -> {
			if (c.waitHours() == null || c.waitHours() < 1 || c.waitHours() > 720) {
				err(errs, n, "Wait must be between 1 and 720 hours");
			}
			needNext(n, byId, errs);
		}
		case EXIT -> {
			if (c.exitKind() == null) {
				err(errs, n, "Choose how this exit behaves");
			}
		}
		case DECISION -> checkDecision(n, byId, errs);
		}
	}

	private static void needNext(NodeDef n, Map<String, NodeDef> byId, List<ValidationError> errs) {
		if (blank(n.next())) {
			err(errs, n, "Choose the next step");
		} else if (!byId.containsKey(n.next())) {
			err(errs, n, "Next step '" + n.next() + "' does not exist");
		}
	}

	private static void checkDecision(NodeDef n, Map<String, NodeDef> byId, List<ValidationError> errs) {
		NodeConfig c = n.config();
		List<Branch> bs = c.branches();
		if (bs.isEmpty()) {
			err(errs, n, "Add at least one branch");
			return;
		}
		boolean anyStatus = false;
		boolean anyField = false;
		boolean hasElse = false;
		Set<StatusCode> seen = EnumSet.noneOf(StatusCode.class);

		for (Branch b : bs) {
			if (b.to() == null || !byId.containsKey(b.to())) {
				err(errs, n, "Branch '" + nz(b.label()) + "' points to a step that does not exist");
			}
			if (b.afterDays() != null && (b.afterDays() < 0 || b.afterDays() > 365)) {
				err(errs, n, "Branch '" + nz(b.label()) + "': day must be between 0 and 365");
			}
			if (b.fallback() != null) {
				if (b.fallback().cause() == null) {
					err(errs, n, "Branch '" + nz(b.label()) + "': fallback has no cause");
				}
				if (b.fallback().to() == null || !byId.containsKey(b.fallback().to())) {
					err(errs, n, "Branch '" + nz(b.label()) + "': fallback step does not exist");
				}
			}
			Condition w = b.when();
			if (w == null) {
				hasElse = true;
				continue;
			}
			boolean isStatus = w.status() != null;
			boolean isField = w.field() != null || w.op() != null || w.value() != null;
			if (isStatus == isField) {
				err(errs, n, "Branch '" + nz(b.label()) + "': set either a status or a field condition");
				continue;
			}
			if (isStatus) {
				anyStatus = true;
				if (!seen.add(w.status())) {
					err(errs, n, "Status " + w.status() + " is used by more than one branch");
				}
			} else {
				anyField = true;
				if (w.field() == null || w.op() == null || w.value() == null || w.value() < 0) {
					err(errs, n, "Branch '" + nz(b.label()) + "': field, operator and a value of 0 or more are needed");
				}
			}
		}

		if (anyStatus && anyField) {
			err(errs, n, "A decision cannot mix status and field conditions");
		}
		if (anyStatus) {
			if (c.waitHours() == null || c.waitHours() < 1 || c.waitHours() > 168) {
				err(errs, n, "Wait for the delivery report must be between 1 and 168 hours");
			}
			if (!seen.contains(StatusCode.PAID)) {
				err(errs, n, "Add a Paid branch that exits");
			}
		} else {
			if (c.waitHours() != null && c.waitHours() != 0) {
				err(errs, n, "A condition decision runs straight away; wait must be empty or 0");
			}
			if (!hasElse) {
				err(errs, n, "Add an 'otherwise' branch (no condition)");
			}
		}
	}

	/** Every step reachable from start, and no loops (repeating is done only by the Next cycle exit). */
	private static void checkGraph(JourneyDef j, Map<String, NodeDef> byId, List<ValidationError> errs) {
		Map<String, Integer> color = new HashMap<>();
		Set<String> loopReported = new HashSet<>();
		dfs(j.start(), byId, color, loopReported, errs);
		for (String id : byId.keySet()) {
			if (!color.containsKey(id)) {
				errs.add(new ValidationError(id, "This step can never be reached from the start"));
			}
		}
	}

	private static void dfs(String id, Map<String, NodeDef> byId, Map<String, Integer> color,
			Set<String> loopReported, List<ValidationError> errs) {
		color.put(id, 1);
		for (String to : edges(byId.get(id))) {
			Integer cc = color.get(to);
			if (cc == null) {
				dfs(to, byId, color, loopReported, errs);
			} else if (cc == 1 && loopReported.add(to)) {
				errs.add(new ValidationError(to, "Loop: steps cannot lead back to an earlier step. Use the Next cycle exit to repeat"));
			}
		}
		color.put(id, 2);
	}

	static List<String> edges(NodeDef n) {
		List<String> out = new ArrayList<>();
		if (n.next() != null) {
			out.add(n.next());
		}
		for (Branch b : n.config().branches()) {
			if (b.to() != null) {
				out.add(b.to());
			}
			if (b.fallback() != null && b.fallback().to() != null) {
				out.add(b.fallback().to());
			}
		}
		return out;
	}

	private static void err(List<ValidationError> errs, NodeDef n, String msg) {
		errs.add(new ValidationError(n.id(), msg));
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}
}
