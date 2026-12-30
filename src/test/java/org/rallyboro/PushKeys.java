package org.rallyboro;

import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import java.nio.ByteBuffer;

public final class PushKeys {
  private PushKeys() {}

  public static String publicKey(ECKey key) {
    return Base64URL.encode(
            ByteBuffer.allocate(65).put((byte) 4).put(key.getX().decode()).put(key.getY().decode()).array())
        .toString();
  }
}
