package com.fortune4.challanrecovery.admin.totp;

import java.io.ByteArrayOutputStream;

/** RFC 4648 Base32 (the format authenticator apps use for secrets). */
public final class Base32 {
	private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

	private Base32() {
	}

	public static String encode(byte[] data) {
		StringBuilder sb = new StringBuilder();
		int buffer = 0, bits = 0;
		for (byte b : data) {
			buffer = (buffer << 8) | (b & 0xff);
			bits += 8;
			while (bits >= 5) {
				sb.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31));
				bits -= 5;
				buffer &= (1 << bits) - 1;
			}
		}
		if (bits > 0)
			sb.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
		return sb.toString();
	}

	public static byte[] decode(String text) {
		String s = text.replace(" ", "").replace("-", "").replace("=", "").toUpperCase();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		int buffer = 0, bits = 0;
		for (char c : s.toCharArray()) {
			int v = ALPHABET.indexOf(c);
			if (v < 0)
				throw new IllegalArgumentException("Invalid Base32 character: " + c);
			buffer = (buffer << 5) | v;
			bits += 5;
			if (bits >= 8) {
				out.write((buffer >> (bits - 8)) & 0xff);
				bits -= 8;
				buffer &= (1 << bits) - 1;
			}
		}
		return out.toByteArray();
	}
}
