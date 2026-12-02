package com.fortune4.challanrecovery.admin.enums;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import static com.fortune4.challanrecovery.admin.enums.Permission.*;

/**
 * Role -> permissions, following MIS Dashboard Requirements section 2 and SOW
 * 3.9.
 */
public enum Role {
	ADMIN(EnumSet.allOf(Permission.class)), SENIOR_OFFICER(EnumSet.of(EXECUTIVE, RECOVERY, DIVISION)),
	DIVISION_OFFICER(EnumSet.of(EXECUTIVE, RECOVERY, CHANNEL, CAMPAIGN, SPEND, RECONCILIATION, DIVISION,
			CITIZEN_RESPONSES, EXPORT)),
	CAMPAIGN_MANAGER(EnumSet.of(CHANNEL, CAMPAIGN, CITIZEN_RESPONSES, CAMPAIGN_EDIT)),
	FINANCE_AUDIT(EnumSet.of(SPEND, RECONCILIATION, EXPORT)), VIEW_ONLY(EnumSet.of(EXECUTIVE));

	private final Set<Permission> permissions;

	Role(Set<Permission> permissions) {
		this.permissions = permissions;
	}

	public Set<Permission> getPermissions() {
		return permissions;
	}

	public List<String> getPermissionLabels() {
		return permissions.stream().map(Permission::getLabel).toList();
	}

	/** "CAMPAIGN_MANAGER" -> "Campaign manager" (for the sidebar). */
	public String getLabel() {
		String s = name().replace('_', ' ').toLowerCase();
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	public String getShortLabel() {
		return switch (this) {
		case ADMIN -> "Admin";
		case SENIOR_OFFICER -> "Senior";
		case DIVISION_OFFICER -> "Division";
		case CAMPAIGN_MANAGER -> "Campaign";
		case FINANCE_AUDIT -> "Finance";
		case VIEW_ONLY -> "View";
		};
	}
}
