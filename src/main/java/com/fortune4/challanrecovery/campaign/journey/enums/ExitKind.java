package com.fortune4.challanrecovery.campaign.journey.enums;

public enum ExitKind {
	/** Stop reminders for this person. */
	STOP,
	/** Stop because the challans were paid. */
	PAID,
	/** Join the next cycle (up to max_cycles). */
	NEXT_CYCLE
}
