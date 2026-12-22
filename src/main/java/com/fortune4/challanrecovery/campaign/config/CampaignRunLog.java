package com.fortune4.challanrecovery.campaign.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public final class CampaignRunLog {

	private static final Logger LOG = LoggerFactory.getLogger("CAMPAIGN_RUN");
	private static final String KEY = "campaignId";

	private CampaignRunLog() {
	}

	public static void bind(Long campaignId) {
		MDC.put(KEY, campaignId == null ? "-" : String.valueOf(campaignId));
	}

	public static void unbind() {
		MDC.remove(KEY);
	}

	public static String mask(String mobile) {
		if (mobile == null) {
			return "NA";
		}
		String d = mobile.replaceAll("\\D+", "");
		return d.length() < 4 ? "NA" : d.substring(0, 2) + "XXXXXX" + d.substring(d.length() - 2);
	}

	public static void launched(String name, String firstChannel, long audienceRows, long challanRows,
			String nextActionAt) {
		LOG.info("LAUNCH name='{}' firstChannel={} audience={} challans={} firstSendAt={}", name, firstChannel,
				audienceRows, challanRows, nextActionAt);
	}

	public static void batchStart(int due) {
		LOG.info("BATCH_START due={}", due);
	}

	public static void batchEnd(int processed, int sent) {
		LOG.info("BATCH_END processed={} sent={}", processed, sent);
		CampaignOverviewLog.flush();
	}

	public static void running() {
		LOG.info("CAMPAIGN_RUNNING first batch picked up");
	}

	public static void step(String node, String channel, long audienceId, Object userId, String mobile, String msgId) {
		LOG.info("SENT node={} channel={} audience={} user={} mobile={} msgId={}", node, channel, audienceId, userId,
				mask(mobile), msgId);
	}
	
	public static void event(long audienceId, String what, String detail) {
		LOG.info("EVENT audience={} {} {}", audienceId, what, detail);
	}

	public static void failed(String node, String channel, long audienceId, String mobile, String reason) {
		LOG.warn("FAILED node={} channel={} audience={} mobile={} reason={}", node, channel, audienceId,
				mask(mobile), reason);
	}

	public static void finished(long audienceId, String state, String reason) {
		LOG.info("AUDIENCE_END audience={} state={} reason={}", audienceId, state, reason);
	}
	
	public static void node(long audienceId, String nodeId, String type, String vehicleOrNote) {
		LOG.info("NODE audience={} node={} type={} {}", audienceId, nodeId, type, vehicleOrNote);
	}
}