package com.fortune4.challanrecovery.imports.client;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.fortune4.challanrecovery.imports.dto.PortalPage;

@Component
public class PortalHttpClient implements ChallanPortalClient {

    private final RestClient rest;

    public PortalHttpClient(
            @Value("${challan.portal.base-url}") String baseUrl) {

        this.rest = RestClient.builder()
                .baseUrl(baseUrl)
                .build();
    }

    @Override
    public PortalPage fetchPending(
            String source,
            Instant updatedSince,
            String cursor) {

        return rest.get()
                .uri(uriBuilder -> {

                    uriBuilder.path("/v1/challans")
                            .queryParam("limit", 1000)
                            .queryParam("status", "PENDING");

                    if (updatedSince != null) {
                        uriBuilder.queryParam(
                                "updated_since", updatedSince.toString()
                        );
                    }

                    if (cursor != null) {
                        uriBuilder.queryParam("cursor", cursor);
                    }

                    return uriBuilder.build();
                })
                .retrieve()
                .body(PortalPage.class);
    }
}
