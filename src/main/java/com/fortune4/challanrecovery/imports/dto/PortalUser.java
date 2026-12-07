package com.fortune4.challanrecovery.imports.dto;

public record PortalUser(
		String userId,
		String ownerName,
		String mobile,
		String mobileValid,
		String language,
		String whatsappCapable,
		String dndRegistered,
		String optedOut,
		String holdoutGroup,
		String division,
		String vehicleNo,
		String vehicleType) {
}
