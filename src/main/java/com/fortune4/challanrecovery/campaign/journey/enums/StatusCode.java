package com.fortune4.challanrecovery.campaign.journey.enums;

/** Result of the last message of the cycle, evaluated by a status decision. */
public enum StatusCode {
	PAID, DELIVERED_UNPAID, FAILED_OR_EXPIRED, NOT_DELIVERED_OR_NOT_READ, READ_UNPAID
}
