package com.fortune4.challanrecovery.channel.whatsapp.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(WhatsAppProperties.class)
public class WhatsAppConfig {

	@Bean
	RestClient whatsAppRestClient(WhatsAppProperties props) {
		return RestClient.builder().baseUrl(props.baseUrl()).build();
	}
}
