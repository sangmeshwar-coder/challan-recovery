package com.fortune4.challanrecovery.admin.config;

import com.fortune4.challanrecovery.admin.totp.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TwoFactorConfig {

	/**
	 * Key for encrypting authenticator secrets: env var TOTP_ENCRYPTION_KEY, base64
	 * of 32 random bytes.
	 */
	@Bean
	SecretCipher secretCipher(@Value("${totp.encryption-key:}") String key) {
		if (key.isBlank()) {
			throw new IllegalStateException("Set TOTP_ENCRYPTION_KEY to a base64 string of 32 random bytes "
					+ "(see README). Authenticator secrets cannot be stored without it.");
		}
		return new SecretCipher(key);
	}
}
