package com.fortune4.challanrecovery.campaign.journey.dto;

import com.fortune4.challanrecovery.campaign.journey.enums.FallbackCause;

/** Used instead of the branch target when the cause applies, e.g. person not on WhatsApp. */
public record Fallback(FallbackCause cause, String to) {
}
