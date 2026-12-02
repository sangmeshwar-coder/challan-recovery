package com.fortune4.challanrecovery.imports.client;

import java.time.Instant;

import com.fortune4.challanrecovery.imports.dto.PortalPage;

public interface ChallanPortalClient {

	PortalPage fetchPending(String source, Instant updatedSince, String cursor);

}
