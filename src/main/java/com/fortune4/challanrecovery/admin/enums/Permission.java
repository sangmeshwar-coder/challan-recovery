package com.fortune4.challanrecovery.admin.enums;

public enum Permission {

	EXECUTIVE("Executive summary"), RECOVERY("Recovery dashboard"), CHANNEL("Channel performance"),
	CAMPAIGN("Campaign performance"), SPEND("Spend and return"), RECONCILIATION("Reconciliation and exceptions"),
	SYNC_HEALTH("Data update health"), DIVISION("Division performance"), CITIZEN_RESPONSES("Citizen responses"),
	CAMPAIGN_EDIT("Edit campaigns and templates"), EXPORT("Export data"), USER_MANAGE("Manage users and roles"),
	AUDIT_VIEW("View audit log");

	private final String label;

	Permission(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}
}
