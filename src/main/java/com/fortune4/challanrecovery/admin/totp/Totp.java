package com.fortune4.challanrecovery.admin.totp;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;

/**
 * RFC 6238 time-based one-time passwords: SHA-1, 6 digits, 30 second steps
 * (what Google Authenticator and Microsoft Authenticator use).
 */
public final class Totp {
	public static final String ISSUER = "Challan Recovery";
	public static final int STEP_SECONDS = 30;
	private static final SecureRandom RANDOM = new SecureRandom();

	private Totp() {
	}

	/** New 160-bit secret, Base32 encoded (32 characters). */
	public static String newSecret() {
		byte[] b = new byte[20];
		RANDOM.nextBytes(b);
		return Base32.encode(b);
	}

	public static long stepAt(Instant t) {
		return t.getEpochSecond() / STEP_SECONDS;
	}

	public static String codeAt(String base32Secret, long step) {
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(Base32.decode(base32Secret), "HmacSHA1"));
			byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
			int o = h[h.length - 1] & 0x0f;
			int bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
			return String.format("%06d", bin % 1_000_000);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Accepts the current 30s step and one step either side (phone clock drift). A
	 * step at or below lastUsedStep is refused, so a code can never be used twice.
	 * 
	 * @return the matching step, or -1 if the code is not acceptable
	 */
	public static long verify(String base32Secret, String code, Instant now, long lastUsedStep) {
		if (code == null || !code.matches("\\d{6}"))
			return -1;
		long current = stepAt(now);
		long match = -1;
		for (long s = current - 1; s <= current + 1; s++) {
			boolean same = MessageDigest.isEqual(codeAt(base32Secret, s).getBytes(StandardCharsets.UTF_8),
					code.getBytes(StandardCharsets.UTF_8));
			if (same && s > lastUsedStep)
				match = s;
		}
		return match;
	}

	/** The string inside the QR code. */
	public static String otpauthUri(String issuer, String account, String base32Secret) {
		return "otpauth://totp/" + enc(issuer) + ":" + enc(account) + "?secret=" + base32Secret + "&issuer="
				+ enc(issuer) + "&algorithm=SHA1&digits=6&period=" + STEP_SECONDS;
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
	}
}
