package com.fortune4.challanrecovery.campaign.service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.stereotype.Component;

import com.fortune4.challanrecovery.campaign.config.CampaignProperties;

/** Sending hours, Sundays and holidays (IST). Moved out of CampaignSendService unchanged. */
@Component
public class SendingWindow {

	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

	private final CampaignProperties props;

	public SendingWindow(CampaignProperties props) {
		this.props = props;
	}

	public boolean isAllowed(Instant instant) {
		ZonedDateTime ist = instant.atZone(IST);
		if (ist.getDayOfWeek() == DayOfWeek.SUNDAY) {
			return false;
		}
		List<String> holidays = props.sending().holidays();
		if (holidays != null && holidays.contains(ist.toLocalDate().toString())) {
			return false;
		}
		int hour = ist.getHour();
		return hour >= props.sending().startHour() && hour < props.sending().endHour();
	}

	public Instant nextAllowed(Instant from) {
		ZonedDateTime zdt = from.atZone(IST);
		int startHour = props.sending().startHour();
		LocalDate date = zdt.getHour() < startHour ? zdt.toLocalDate() : zdt.toLocalDate().plusDays(1);
		List<String> holidays = props.sending().holidays();
		while (date.getDayOfWeek() == DayOfWeek.SUNDAY || (holidays != null && holidays.contains(date.toString()))) {
			date = date.plusDays(1);
		}
		return date.atTime(startHour, 0).atZone(IST).toInstant();
	}
}
