package org.rallyboro.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class ContactCipher {
  private final SecureRandom random = new SecureRandom();
  private final SecretKeySpec key;

  public ContactCipher(byte[] master, String purpose) {
    if (master.length != 32) {
      throw new IllegalArgumentException("Expected a 32-byte contact key.");
    }
    key = new SecretKeySpec(deriveKey(master, purpose), "AES");
  }

  static byte[] deriveKey(byte[] master, String label) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(master, "HmacSHA256"));
      return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException(ex);
    }
  }

  public byte[] encrypt(UUID id, String text) {
    if (text == null) {
      return null;
    }
    byte[] nonce = new byte[12];
    random.nextBytes(nonce);
    byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, id, nonce, text.getBytes(StandardCharsets.UTF_8));
    return ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array();
  }

  public String decrypt(UUID id, byte[] value) {
    if (value == null) {
      return null;
    }
    ByteBuffer buffer = ByteBuffer.wrap(value);
    byte[] nonce = new byte[12];
    buffer.get(nonce);
    byte[] ciphertext = new byte[buffer.remaining()];
    buffer.get(ciphertext);
    return new String(crypt(Cipher.DECRYPT_MODE, id, nonce, ciphertext), StandardCharsets.UTF_8);
  }

  private byte[] crypt(int mode, UUID id, byte[] nonce, byte[] input) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode, key, new GCMParameterSpec(128, nonce));
      cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
      return cipher.doFinal(input);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot process encrypted contact.", e);
    }
  }
}
