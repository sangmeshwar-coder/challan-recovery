package com.fortune4.challanrecovery.admin.service;

import com.fortune4.challanrecovery.admin.entity.AppUser;
import com.fortune4.challanrecovery.admin.entity.BackupCode;
import com.fortune4.challanrecovery.admin.repository.AppUserRepository;
import com.fortune4.challanrecovery.admin.repository.BackupCodeRepository;
import com.fortune4.challanrecovery.admin.totp.SecretCipher;
import com.fortune4.challanrecovery.admin.totp.Totp;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Service
public class TwoFactorService {
	private static final int BACKUP_CODE_COUNT = 10;
	private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O/1/I
	private static final SecureRandom RANDOM = new SecureRandom();

	private final AppUserRepository users;
	private final BackupCodeRepository backupCodes;
	private final SecretCipher cipher;
	private final PasswordEncoder encoder;

	public TwoFactorService(AppUserRepository users, BackupCodeRepository backupCodes, SecretCipher cipher,
			PasswordEncoder encoder) {
		this.users = users;
		this.backupCodes = backupCodes;
		this.cipher = cipher;
		this.encoder = encoder;
	}

	/** Checks a 6-digit code for an enrolled user. A code is accepted once only. */
	@Transactional
	public boolean verifyTotp(AppUser u, String code) {
		if (!u.isTotpEnabled() || u.getTotpSecret() == null)
			return false;
		long last = u.getTotpLastStep() == null ? -1 : u.getTotpLastStep();
		long step = Totp.verify(cipher.decrypt(u.getTotpSecret()), code, Instant.now(), last);
		if (step < 0)
			return false;
		u.setTotpLastStep(step);
		users.save(u);
		return true;
	}

	/**
	 * Stores the (encrypted) secret after the user proved the app works, and
	 * creates backup codes.
	 */
	@Transactional
	public List<String> enable(AppUser u, String plainSecret, long usedStep) {
		u.setTotpSecret(cipher.encrypt(plainSecret));
		u.setTotpEnabled(true);
		u.setTotpLastStep(usedStep);
		users.save(u);
		return regenerateBackupCodes(u);
	}

	/**
	 * Replaces all backup codes. @return the new codes, formatted XXXXX-XXXXX;
	 * shown to the user once only.
	 */
	@Transactional
	public List<String> regenerateBackupCodes(AppUser u) {
		backupCodes.deleteByUserId(u.getId());
		List<String> shown = new ArrayList<>();
		for (int i = 0; i < BACKUP_CODE_COUNT; i++) {
			StringBuilder raw = new StringBuilder();
			for (int j = 0; j < 10; j++)
				raw.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
			backupCodes.save(new BackupCode(u.getId(), encoder.encode(raw.toString())));
			shown.add(raw.substring(0, 5) + "-" + raw.substring(5));
		}
		return shown;
	}

	@Transactional
	public boolean useBackupCode(AppUser u, String input) {
		String norm = input.replace("-", "").replace(" ", "").toUpperCase();
		if (!norm.matches("[A-HJ-NP-Z2-9]{10}"))
			return false;
		for (BackupCode b : backupCodes.findByUserIdAndUsedAtIsNull(u.getId())) {
			if (encoder.matches(norm, b.getCodeHash())) {
				b.setUsedAt(Instant.now());
				backupCodes.save(b);
				return true;
			}
		}
		return false;
	}

	public long remainingBackupCodes(AppUser u) {
		return backupCodes.countByUserIdAndUsedAtIsNull(u.getId());
	}

	/**
	 * Account recovery: forget the authenticator; the user must enrol a new one at
	 * next login.
	 */
	@Transactional
	public void reset(AppUser u) {
		u.setTotpSecret(null);
		u.setTotpEnabled(false);
		u.setTotpLastStep(null);
		users.save(u);
		backupCodes.deleteByUserId(u.getId());
	}

	/** QR code as a data: URI for an <img>. */
	public String qrDataUri(String text) {
		try {
			BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 240, 240,
					Map.of(EncodeHintType.MARGIN, 1));
			BufferedImage img = new BufferedImage(m.getWidth(), m.getHeight(), BufferedImage.TYPE_INT_RGB);
			for (int x = 0; x < m.getWidth(); x++)
				for (int y = 0; y < m.getHeight(); y++)
					img.setRGB(x, y, m.get(x, y) ? 0x000000 : 0xFFFFFF);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ImageIO.write(img, "png", out);
			return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
		} catch (Exception e) {
			throw new IllegalStateException("Could not create QR code", e);
		}
	}
}
