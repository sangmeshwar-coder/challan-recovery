package com.fortune4.challanrecovery.admin.web;

import org.springframework.stereotype.Component;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Component("dateFmt")
public class DateFmt {
	
	private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
	private static final DateTimeFormatter ABSOLUTE = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
	private static final DateTimeFormatter DAY_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

	/**
	 * Exact date and time, used in the CSV export ("Today" means nothing in a saved
	 * file).
	 */
	public static String fmt(Instant t) {
		return t == null ? "—" : ABSOLUTE.format(t.atZone(IST));
	}

	/** Audit log "When": "Today 13:52", "Yesterday 16:40", "24 Nov 18:10". */
	public String format(Instant t) {
		if (t == null)
			return "—";
		ZonedDateTime z = t.atZone(IST);
		return dayName(z) + " " + TIME.format(z);
	}

	/** Users table "Last active": "Today 14:02", "Yesterday", "12 Nov". */
	public String lastActive(Instant t) {
		if (t == null)
			return "—";
		ZonedDateTime z = t.atZone(IST);
		String day = dayName(z);
		return day.equals("Today") ? "Today " + TIME.format(z) : day;
	}

	private static String dayName(ZonedDateTime z) {
		LocalDate d = z.toLocalDate(), today = LocalDate.now(IST);
		if (d.equals(today))
			return "Today";
		if (d.equals(today.minusDays(1)))
			return "Yesterday";
		return (d.getYear() == today.getYear() ? DAY : DAY_YEAR).format(d);
	}
}