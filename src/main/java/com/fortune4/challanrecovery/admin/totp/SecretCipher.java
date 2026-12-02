package com.fortune4.challanrecovery.admin.totp;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/** AES-256-GCM. Stored value = base64(12-byte random IV + ciphertext + tag). */
public final class SecretCipher {
	private static final SecureRandom RANDOM = new SecureRandom();
	private final SecretKeySpec key;

	public SecretCipher(String base64Key) {
		byte[] k = Base64.getDecoder().decode(base64Key.trim());
		if (k.length != 32)
			throw new IllegalStateException("totp.encryption-key must be exactly 32 bytes, base64 encoded");
		this.key = new SecretKeySpec(k, "AES");
	}

	public String encrypt(String plain) {
		try {
			byte[] iv = new byte[12];
			RANDOM.nextBytes(iv);
			Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
			c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
			byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			byte[] out = new byte[iv.length + ct.length];
			System.arraycopy(iv, 0, out, 0, iv.length);
			System.arraycopy(ct, 0, out, iv.length, ct.length);
			return Base64.getEncoder().encodeToString(out);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Encryption failed", e);
		}
	}

	public String decrypt(String stored) {
		try {
			byte[] in = Base64.getDecoder().decode(stored);
			Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
			c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, in, 0, 12));
			return new String(c.doFinal(in, 12, in.length - 12), StandardCharsets.UTF_8);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Decryption failed (wrong key or tampered data)", e);
		}
	}
}
