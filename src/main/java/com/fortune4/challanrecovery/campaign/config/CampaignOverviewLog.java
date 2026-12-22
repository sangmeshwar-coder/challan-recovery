package com.fortune4.challanrecovery.campaign.config;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CampaignOverviewLog {

	private static final Logger LOG = LoggerFactory.getLogger("CAMPAIGN_OVERVIEW");
	private static final String NOT_STARTED = "(not started)";

	private record Key(long campaignId, int cycle, String node) {
	}

	private static final class Stat {
		int in;
		int out;
		int sent;
		int skipped;
		int deferred;
		int retries;
		int gaveUp;
		boolean dirty;
		boolean doneLogged;
		final Map<String, Integer> next = new LinkedHashMap<>();
		final Map<String, Integer> why = new LinkedHashMap<>();
		final Map<String, Integer> ended = new LinkedHashMap<>();

		void touch() {
			dirty = true;
			doneLogged = false;
		}
	}

	private static final Map<Key, Stat> STATS = new LinkedHashMap<>();

	private CampaignOverviewLog() {
	}

	private static Stat stat(long campaignId, int cycle, String node) {
		Key key = new Key(campaignId, cycle, node == null ? NOT_STARTED : node);
		return STATS.computeIfAbsent(key, k -> new Stat());
	}

	private static void inc(Map<String, Integer> map, String key) {
		map.merge(key, 1, Integer::sum);
	}

	public static synchronized void launched(long campaignId, String name, long audience) {
		LOG.info("[c={}] LAUNCHED '{}' audience={}", campaignId, name, audience);
	}

	public static synchronized void entered(long campaignId, int cycle, String node) {
		Stat s = stat(campaignId, cycle, node);
		s.in++;
		s.touch();
	}

	public static synchronized void moved(long campaignId, int cycle, String from, String to, String why) {
		Stat f = stat(campaignId, cycle, from);
		f.out++;
		inc(f.next, to == null ? NOT_STARTED : to);
		if (why != null) {
			inc(f.why, why);
		}
		f.touch();

		Stat t = stat(campaignId, cycle, to);
		t.in++;
		t.touch();
	}

	public static synchronized void nextCycle(long campaignId, int oldCycle, String from, String startNode) {
		int nextCycle = oldCycle + 1;
		Stat f = stat(campaignId, oldCycle, from);
		f.out++;
		inc(f.next, "cycle " + nextCycle);
		f.touch();

		Stat t = stat(campaignId, nextCycle, startNode);
		t.in++;
		t.touch();
	}

	public static synchronized void ended(long campaignId, int cycle, String node, String state) {
		Stat s = stat(campaignId, cycle, node);
		s.out++;
		inc(s.ended, state);
		s.touch();
	}

	public static synchronized void sent(long campaignId, int cycle, String node) {
		Stat s = stat(campaignId, cycle, node);
		s.sent++;
		s.touch();
	}

	public static synchronized void skipped(long campaignId, int cycle, String node) {
		Stat s = stat(campaignId, cycle, node);
		s.skipped++;
		s.touch();
	}

	public static synchronized void deferred(long campaignId, int cycle, String node) {
		Stat s = stat(campaignId, cycle, node);
		s.deferred++;
		s.touch();
	}

	public static synchronized void failedAttempt(long campaignId, int cycle, String node, boolean gaveUp) {
		Stat s = stat(campaignId, cycle, node);
		s.retries++;
		if (gaveUp) {
			s.gaveUp++;
		}
		s.touch();
	}

	public static synchronized void flush() {
		for (Map.Entry<Key, Stat> entry : STATS.entrySet()) {
			Key k = entry.getKey();
			Stat s = entry.getValue();
			if (!s.dirty) {
				continue;
			}
			int waiting = s.in - s.out;
			boolean done = waiting <= 0;
			if (done && s.doneLogged) {
				s.dirty = false;
				continue;
			}

			StringBuilder sb = new StringBuilder();
			sb.append("[c=").append(k.campaignId())
					.append("] cycle ").append(k.cycle())
					.append(" | ").append(k.node())
					.append(" | ").append(done ? "DONE" : "IN PROGRESS, waiting=" + waiting)
					.append(" | reached=").append(s.in);

			if (s.sent > 0 || s.retries > 0) {
				sb.append(" sent=").append(s.sent).append(" failed=").append(s.gaveUp);
				if (s.retries > 0) {
					sb.append(" (").append(s.retries).append(" failed attempts)");
				}
			}
			if (s.skipped > 0) {
				sb.append(" skipped=").append(s.skipped);
			}
			if (s.deferred > 0) {
				sb.append(" deferred=").append(s.deferred);
			}
			if (!s.why.isEmpty()) {
				sb.append(" | reason: ").append(formatMap(s.why));
			}
			if (!s.next.isEmpty()) {
				sb.append(" | next: ").append(formatMap(s.next));
			}
			if (!s.ended.isEmpty()) {
				sb.append(" | ended: ").append(formatMap(s.ended));
			}

			LOG.info(sb.toString());
			s.dirty = false;
			if (done) {
				s.doneLogged = true;
			}
		}
	}

	private static String formatMap(Map<String, Integer> map) {
		return map.entrySet().stream()
				.map(e -> e.getKey() + "=" + e.getValue())
				.collect(Collectors.joining(", "));
	}
}
