package org.rallyboro.security;

import java.util.regex.Pattern;

/** URL-safe unpadded representation of a 32-byte invitation, guest or calendar token. */
public final class TokenFormat {
  private static final Pattern URL_TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");

  private TokenFormat() {}

  public static boolean isValid(String token) {
    return token != null && URL_TOKEN.matcher(token).matches();
  }
}
